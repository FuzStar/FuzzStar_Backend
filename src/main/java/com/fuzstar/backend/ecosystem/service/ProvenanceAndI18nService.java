package com.fuzstar.backend.ecosystem.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.ecosystem.mapper.ArtworkProvenanceRecordMapper;
import com.fuzstar.backend.ecosystem.mapper.ContentTranslationMapper;
import com.fuzstar.backend.ecosystem.model.ArtworkProvenanceRecord;
import com.fuzstar.backend.ecosystem.model.ContentTranslation;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class ProvenanceAndI18nService {

    private static final Set<String> TRANSLATION_TARGET_TYPES = Set.of("ARTWORK", "FURSONA", "CONVENTION", "ANNOUNCEMENT");
    private static final Set<String> PRIVILEGED_ROLES = Set.of("ADMIN", "MODERATOR");

    private final ArtworkProvenanceRecordMapper provenanceMapper;
    private final ContentTranslationMapper translationMapper;
    private final DynamicConfigService configService;

    @Autowired(required = false)
    private ArtworkMapper artworkMapper;
    @Autowired(required = false)
    private FursonaMapper fursonaMapper;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;
    @Autowired(required = false)
    private AbacPolicyEngine abac;
    @Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;

    public ProvenanceAndI18nService(ArtworkProvenanceRecordMapper provenanceMapper,
                                    ContentTranslationMapper translationMapper,
                                    DynamicConfigService configService) {
        this.provenanceMapper = provenanceMapper;
        this.translationMapper = translationMapper;
        this.configService = configService;
    }

    @Transactional
    public ArtworkProvenanceRecord appendProvenance(Long artworkId, String fileSha256,
                                                    List<Long> wipMediaIds, String note, Long userId) {
        if (!configService.getBoolean("feature.provenance.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Artwork provenance is disabled");
        }
        if (artworkId == null || artworkId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "artworkId is required");
        }
        if (artworkMapper != null) {
            Artwork artwork = artworkMapper.selectById(artworkId);
            if (artwork == null || artwork.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
            }
            if (!Objects.equals(artwork.getAuthorUserId(), userId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Only the artwork author can append provenance");
            }
        }
        if (fileSha256 == null || !fileSha256.trim().matches("^[0-9a-fA-F]{64}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "fileSha256 must be 64 hex characters");
        }
        String sha = fileSha256.trim().toLowerCase(Locale.ROOT);
        if (wipMediaIds != null) {
            if (wipMediaIds.size() > 20) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many WIP media items");
            }
            if (mediaOwnershipGuard != null) {
                for (Long mediaId : wipMediaIds) {
                    if (mediaId == null) {
                        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "wipMediaIds must not contain null");
                    }
                    if (userId == null) {
                        throw new BusinessException(ErrorCode.FORBIDDEN, "Unable to verify media ownership");
                    }
                    mediaOwnershipGuard.assertOwned(userId, mediaId);
                }
            }
        }
        String cleanNote = cleanText(note, 300, "note", true);
        assertSafe(cleanNote);
        ArtworkProvenanceRecord latest = provenanceMapper.selectOne(
                new LambdaQueryWrapper<ArtworkProvenanceRecord>()
                        .eq(ArtworkProvenanceRecord::getArtworkId, artworkId)
                        .orderByDesc(ArtworkProvenanceRecord::getVersionNo)
                        .last("LIMIT 1"));
        int nextVersion = latest == null ? 1 : latest.getVersionNo() + 1;
        String prevHash = latest == null ? "" : latest.getEntryHash();
        String entryHash = computeEntryHash(artworkId, nextVersion, sha, prevHash, cleanNote);

        ArtworkProvenanceRecord rec = new ArtworkProvenanceRecord();
        rec.setArtworkId(artworkId);
        rec.setVersionNo(nextVersion);
        rec.setFileSha256(sha);
        rec.setWipMediaIds(wipMediaIds == null ? List.of() : List.copyOf(wipMediaIds));
        rec.setNote(cleanNote);
        rec.setPrevHash(prevHash);
        rec.setEntryHash(entryHash);
        rec.setCreatedBy(userId);
        rec.setCreatedAt(OffsetDateTime.now());
        try {
            provenanceMapper.insert(rec);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.CONFLICT, "Concurrent provenance update; please retry");
        }
        return rec;
    }

    public Map<String, Object> verifyAndExportBundle(Long artworkId) {
        return verifyAndExportBundle(artworkId, null, null);
    }

    public Map<String, Object> verifyAndExportBundle(Long artworkId, Long viewerId, String viewerRole) {
        if (artworkMapper != null) {
            Artwork artwork = artworkId == null ? null : artworkMapper.selectById(artworkId);
            if (artwork == null || artwork.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
            }
            if (abac != null) {
                abac.assertCanViewArtwork(viewerId, viewerRole, artwork.getAuthorUserId(),
                        artwork.getVisibility(), artwork.getModerationStatus(), artwork.getPublishStatus());
            }
        }
        List<ArtworkProvenanceRecord> records = provenanceMapper.selectList(
                new LambdaQueryWrapper<ArtworkProvenanceRecord>()
                        .eq(ArtworkProvenanceRecord::getArtworkId, artworkId)
                        .orderByAsc(ArtworkProvenanceRecord::getVersionNo)
                        .last("LIMIT 500"));
        boolean valid = true;
        String expectedPrev = "";
        for (ArtworkProvenanceRecord r : records) {
            if (!expectedPrev.equals(r.getPrevHash() == null ? "" : r.getPrevHash())) {
                valid = false;
                break;
            }
            String recomputed = computeEntryHash(r.getArtworkId(), r.getVersionNo(), r.getFileSha256(), expectedPrev, r.getNote());
            if (!recomputed.equals(r.getEntryHash())) {
                valid = false;
                break;
            }
            expectedPrev = r.getEntryHash();
        }
        return Map.of("artworkId", artworkId, "valid", valid, "recordCount", records.size(), "records", records);
    }

    public ContentTranslation upsertTranslation(String targetType, Long targetId, String locale,
                                                String title, String description, Long contributorId) {
        return upsertTranslation(targetType, targetId, locale, title, description, contributorId, "USER");
    }

    @Transactional
    public ContentTranslation upsertTranslation(String targetType, Long targetId, String locale,
                                                String title, String description, Long contributorId,
                                                String contributorRole) {
        if (!configService.getBoolean("feature.i18n_translations.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Content translations are disabled");
        }
        if (targetId == null || targetId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetId is required");
        }
        String type = normalizeTranslationTarget(targetType);
        if (locale == null || locale.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "locale is required");
        }
        String loc = locale.trim();
        Set<String> supported = new HashSet<>(configService.getCsvList("i18n.supported_locales"));
        if (!supported.contains(loc)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported locale: " + loc);
        }
        String cleanTitle = cleanText(title, 200, "title", true);
        String cleanDescription = cleanText(description, 5000, "description", true);
        assertSafe(cleanTitle + " " + cleanDescription);
        assertTranslationTargetVisible(type, targetId, contributorId, contributorRole);
        boolean privileged = contributorRole != null
                && PRIVILEGED_ROLES.contains(contributorRole.toUpperCase(Locale.ROOT));
        ContentTranslation existing = translationMapper.selectOne(
                new LambdaQueryWrapper<ContentTranslation>()
                        .eq(ContentTranslation::getTargetType, type)
                        .eq(ContentTranslation::getTargetId, targetId)
                        .eq(ContentTranslation::getLocale, loc)
                        .last("LIMIT 1"));
        if (existing == null) {
            ContentTranslation row = new ContentTranslation();
            row.setTargetType(type);
            row.setTargetId(targetId);
            row.setLocale(loc);
            row.setTitle(cleanTitle);
            row.setDescription(cleanDescription);
            row.setContributorId(contributorId);
            row.setApproved(true);
            row.setUpdatedAt(OffsetDateTime.now());
            translationMapper.insert(row);
            return row;
        }
        if (!privileged && !Objects.equals(existing.getContributorId(), contributorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the original contributor or a moderator can edit this translation");
        }
        existing.setTitle(cleanTitle);
        existing.setDescription(cleanDescription);
        existing.setContributorId(contributorId);
        existing.setUpdatedAt(OffsetDateTime.now());
        translationMapper.updateById(existing);
        return existing;
    }

    public List<ContentTranslation> listTranslations(String targetType, Long targetId) {
        return listTranslations(targetType, targetId, null, null);
    }

    public List<ContentTranslation> listTranslations(String targetType, Long targetId, Long viewerId, String viewerRole) {
        if (targetId == null || targetId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetId is required");
        }
        String type = normalizeTranslationTarget(targetType);
        assertTranslationTargetVisible(type, targetId, viewerId, viewerRole);
        return translationMapper.selectList(new LambdaQueryWrapper<ContentTranslation>()
                .eq(ContentTranslation::getTargetType, type)
                .eq(ContentTranslation::getTargetId, targetId)
                .orderByAsc(ContentTranslation::getLocale)
                .last("LIMIT 50"));
    }

    private void assertTranslationTargetVisible(String type, Long targetId, Long viewerId, String viewerRole) {
        if ("ARTWORK".equals(type) && artworkMapper != null) {
            Artwork artwork = artworkMapper.selectById(targetId);
            if (artwork == null || artwork.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
            }
            if (abac != null) {
                abac.assertCanViewArtwork(viewerId, viewerRole, artwork.getAuthorUserId(),
                        artwork.getVisibility(), artwork.getModerationStatus(), artwork.getPublishStatus());
            }
        } else if ("FURSONA".equals(type) && fursonaMapper != null) {
            Fursona fursona = fursonaMapper.selectById(targetId);
            if (fursona == null || fursona.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
            }
            if (abac != null) {
                abac.assertCanView(viewerId, viewerRole, fursona.getOwnerUserId(), fursona.getVisibility(), null);
            }
        }
    }

    private String normalizeTranslationTarget(String targetType) {
        if (targetType == null || targetType.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetType is required");
        }
        String type = targetType.trim().toUpperCase(Locale.ROOT);
        if (!TRANSLATION_TARGET_TYPES.contains(type)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported targetType");
        }
        return type;
    }

    private String cleanText(String input, int maxLength, String field, boolean allowEmpty) {
        String raw = input == null ? "" : input;
        String cleaned = safety != null ? safety.sanitizePlainText(raw) : raw;
        cleaned = cleaned.trim();
        if (!allowEmpty && cleaned.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " is required");
        }
        if (cleaned.length() > maxLength) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " exceeds maximum length");
        }
        return cleaned;
    }

    private void assertSafe(String text) {
        if (text == null || text.isBlank() || safety == null) {
            return;
        }
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(text);
        if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
    }

    private static String computeEntryHash(Long artworkId, int versionNo, String fileSha256, String prevHash, String note) {
        return HashUtils.sha256Hex(artworkId + "|" + versionNo + "|" + fileSha256 + "|" + prevHash + "|" + (note == null ? "" : note));
    }
}