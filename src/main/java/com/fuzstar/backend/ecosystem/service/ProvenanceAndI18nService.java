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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class ProvenanceAndI18nService {

    private final ArtworkProvenanceRecordMapper provenanceMapper;
    private final ContentTranslationMapper translationMapper;
    private final DynamicConfigService configService;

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
        ArtworkProvenanceRecord latest = provenanceMapper.selectOne(
                new LambdaQueryWrapper<ArtworkProvenanceRecord>()
                        .eq(ArtworkProvenanceRecord::getArtworkId, artworkId)
                        .orderByDesc(ArtworkProvenanceRecord::getVersionNo)
                        .last("LIMIT 1"));
        int nextVersion = latest == null ? 1 : latest.getVersionNo() + 1;
        String prevHash = latest == null ? "" : latest.getEntryHash();
        String cleanNote = note == null ? "" : note.trim();
        String entryHash = computeEntryHash(artworkId, nextVersion, fileSha256.trim().toLowerCase(Locale.ROOT), prevHash, cleanNote);

        ArtworkProvenanceRecord rec = new ArtworkProvenanceRecord();
        rec.setArtworkId(artworkId);
        rec.setVersionNo(nextVersion);
        rec.setFileSha256(fileSha256.trim().toLowerCase(Locale.ROOT));
        rec.setWipMediaIds(wipMediaIds == null ? List.of() : wipMediaIds);
        rec.setNote(cleanNote);
        rec.setPrevHash(prevHash);
        rec.setEntryHash(entryHash);
        rec.setCreatedBy(userId);
        rec.setCreatedAt(OffsetDateTime.now());
        provenanceMapper.insert(rec);
        return rec;
    }

    public Map<String, Object> verifyAndExportBundle(Long artworkId) {
        List<ArtworkProvenanceRecord> records = provenanceMapper.selectList(
                new LambdaQueryWrapper<ArtworkProvenanceRecord>()
                        .eq(ArtworkProvenanceRecord::getArtworkId, artworkId)
                        .orderByAsc(ArtworkProvenanceRecord::getVersionNo));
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

    @Transactional
    public ContentTranslation upsertTranslation(String targetType, Long targetId, String locale,
                                                String title, String description, Long contributorId) {
        if (!configService.getBoolean("feature.i18n_translations.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Content translations are disabled");
        }
        String loc = locale.trim();
        Set<String> supported = new HashSet<>(configService.getCsvList("i18n.supported_locales"));
        if (!supported.contains(loc)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported locale: " + loc);
        }
        String type = targetType.trim().toUpperCase(Locale.ROOT);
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
            row.setTitle(title == null ? "" : title.trim());
            row.setDescription(description == null ? "" : description.trim());
            row.setContributorId(contributorId);
            row.setApproved(true);
            row.setUpdatedAt(OffsetDateTime.now());
            translationMapper.insert(row);
            return row;
        }
        existing.setTitle(title == null ? "" : title.trim());
        existing.setDescription(description == null ? "" : description.trim());
        existing.setContributorId(contributorId);
        existing.setUpdatedAt(OffsetDateTime.now());
        translationMapper.updateById(existing);
        return existing;
    }

    public List<ContentTranslation> listTranslations(String targetType, Long targetId) {
        return translationMapper.selectList(new LambdaQueryWrapper<ContentTranslation>()
                .eq(ContentTranslation::getTargetType, targetType.trim().toUpperCase(Locale.ROOT))
                .eq(ContentTranslation::getTargetId, targetId)
                .orderByAsc(ContentTranslation::getLocale));
    }

    private static String computeEntryHash(Long artworkId, int versionNo, String fileSha256, String prevHash, String note) {
        return HashUtils.sha256Hex(artworkId + "|" + versionNo + "|" + fileSha256 + "|" + prevHash + "|" + (note == null ? "" : note));
    }
}
