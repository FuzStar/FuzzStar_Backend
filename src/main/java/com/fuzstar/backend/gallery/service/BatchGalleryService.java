package com.fuzstar.backend.gallery.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.gallery.mapper.AlbumArtworkMapper;
import com.fuzstar.backend.gallery.mapper.AlbumMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkFursonaTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkFursuitTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMediaMapper;
import com.fuzstar.backend.gallery.model.Album;
import com.fuzstar.backend.gallery.model.AlbumArtwork;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkFursonaTag;
import com.fuzstar.backend.gallery.model.ArtworkFursuitTag;
import com.fuzstar.backend.gallery.model.ArtworkMedia;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class BatchGalleryService {

    private final ArtworkMapper artworkMapper;
    private final ArtworkMediaMapper artworkMediaMapper;
    private final ArtworkFursonaTagMapper fursonaTagMapper;
    private final ArtworkFursuitTagMapper fursuitTagMapper;
    private final AlbumMapper albumMapper;
    private final AlbumArtworkMapper albumArtworkMapper;
    private final MediaOwnershipGuard mediaOwnershipGuard;
    private final DynamicConfigService configService;
    private final SensitiveWordSafetyAdapter safety;
    private final AbacPolicyEngine abac;
    private final FursonaMapper fursonaMapper;
    private final FursuitMapper fursuitMapper;
    private final ModerationTaskMapper taskMapper;
    private final UserPrivacySettingMapper privacyMapper;
    private final ConventionMapper conventionMapper;
    private final NotificationService notificationService;

    public BatchGalleryService(ArtworkMapper artworkMapper,
                               ArtworkMediaMapper artworkMediaMapper,
                               ArtworkFursonaTagMapper fursonaTagMapper,
                               ArtworkFursuitTagMapper fursuitTagMapper,
                               AlbumMapper albumMapper,
                               AlbumArtworkMapper albumArtworkMapper,
                               MediaOwnershipGuard mediaOwnershipGuard,
                               DynamicConfigService configService,
                               SensitiveWordSafetyAdapter safety,
                               AbacPolicyEngine abac,
                               FursonaMapper fursonaMapper,
                               FursuitMapper fursuitMapper,
                               ModerationTaskMapper taskMapper,
                               UserPrivacySettingMapper privacyMapper,
                               ConventionMapper conventionMapper,
                               NotificationService notificationService) {
        this.artworkMapper = artworkMapper;
        this.artworkMediaMapper = artworkMediaMapper;
        this.fursonaTagMapper = fursonaTagMapper;
        this.fursuitTagMapper = fursuitTagMapper;
        this.albumMapper = albumMapper;
        this.albumArtworkMapper = albumArtworkMapper;
        this.mediaOwnershipGuard = mediaOwnershipGuard;
        this.configService = configService;
        this.safety = safety;
        this.abac = abac;
        this.fursonaMapper = fursonaMapper;
        this.fursuitMapper = fursuitMapper;
        this.taskMapper = taskMapper;
        this.privacyMapper = privacyMapper;
        this.conventionMapper = conventionMapper;
        this.notificationService = notificationService;
    }

    @Transactional
    public List<Artwork> batchImport(Long actorId, String actorRole,
                                     List<Long> mediaIds, Long albumId, Long conventionId,
                                     String rawKind, String titlePrefix, String description,
                                     List<String> tags, String licenseCode, Boolean noAiTraining,
                                     Boolean humanCreatedDeclared,
                                     List<Long> taggedFursonaIds, List<Long> taggedFursuitIds) {
        if (configService.getBoolean("moderation.require_human_created_declaration")
                && !Boolean.TRUE.equals(humanCreatedDeclared)) {
            throw new BusinessException(ErrorCode.HUMAN_DECLARATION_REQUIRED);
        }
        if (mediaIds.size() > 30) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Max 30 images per batch import");
        }
        if (mediaIds.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "mediaIds must not contain null");
        }
        Set<Long> uniqueMediaIds = new LinkedHashSet<>(mediaIds);
        if (uniqueMediaIds.size() != mediaIds.size()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Duplicate mediaIds are not allowed");
        }
        String kind = rawKind == null ? "CON_PHOTO" : rawKind.trim().toUpperCase();
        if (!List.of("ARTWORK", "FURSUIT_PHOTO", "CON_PHOTO", "REFERENCE_UPDATE").contains(kind)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid artwork kind");
        }
        if (titlePrefix != null && titlePrefix.length() > 80) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "titlePrefix too long");
        }
        if (description != null && description.length() > 10000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "description too long");
        }
        List<String> cleanTags = normalizeTags(tags);
        String cleanTitlePrefix = safety.sanitizePlainText(
                titlePrefix == null || titlePrefix.isBlank() ? "Photo" : titlePrefix.trim());
        String cleanDescription = safety.sanitizeMarkdownText(description == null ? "" : description);
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(
                cleanTitlePrefix + " " + cleanDescription + " " + String.join(" ", cleanTags));
        if (check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
        if (albumId != null) {
            Album album = albumMapper.selectById(albumId);
            if (album == null || album.getDeletedAt() != null || !actorId.equals(album.getOwnerUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Target album not found or not owned");
            }
        }
        if (conventionId != null) {
            Convention convention = conventionMapper.selectById(conventionId);
            if (convention == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Convention not found");
            }
        }
        List<Long> fursonaIds = taggedFursonaIds == null ? List.of() : taggedFursonaIds.stream()
                .filter(Objects::nonNull).distinct().toList();
        if (fursonaIds.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tagged fursonas");
        }
        for (Long fid : fursonaIds) {
            Fursona target = fursonaMapper.selectById(fid);
            if (target == null || target.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Tagged fursona not found");
            }
            if (!actorId.equals(target.getOwnerUserId())
                    && ("PRIVATE".equals(target.getVisibility()) || "FOLLOWERS_ONLY".equals(target.getVisibility()))) {
                abac.assertCanView(actorId, actorRole, target.getOwnerUserId(),
                        target.getVisibility(), "APPROVED");
            }
            abac.assertNotBlocked(actorId, target.getOwnerUserId());
        }
        List<Long> fursuitIds = taggedFursuitIds == null ? List.of() : taggedFursuitIds.stream()
                .filter(Objects::nonNull).distinct().toList();
        if (fursuitIds.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tagged fursuits");
        }
        for (Long sid : fursuitIds) {
            Fursuit target = fursuitMapper.selectById(sid);
            if (target == null || target.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Tagged fursuit not found");
            }
            if (!actorId.equals(target.getOwnerUserId())
                    && ("PRIVATE".equals(target.getVisibility()) || "FOLLOWERS_ONLY".equals(target.getVisibility()))) {
                abac.assertCanView(actorId, actorRole, target.getOwnerUserId(),
                        target.getVisibility(), "APPROVED");
            }
            abac.assertNotBlocked(actorId, target.getOwnerUserId());
        }

        String license = licenseCode == null || licenseCode.isBlank()
                ? "ALL_RIGHTS_RESERVED" : licenseCode.trim().toUpperCase();
        boolean preReview = check.decision() == ContentSafetyGateway.Decision.REVIEW
                || "REVIEW_THEN_POST".equals(configService.getString("moderation.mode"));
        String modStatus = preReview ? "PENDING" : "APPROVED";
        OffsetDateTime now = OffsetDateTime.now();

        List<Artwork> created = new ArrayList<>();
        for (int i = 0; i < mediaIds.size(); i++) {
            Long mediaId = mediaIds.get(i);
            mediaOwnershipGuard.assertOwned(actorId, mediaId);

            Artwork a = new Artwork();
            a.setAuthorUserId(actorId);
            a.setKind(kind);
            a.setTitle(cleanTitlePrefix + " #" + (i + 1));
            a.setDescription(cleanDescription);
            a.setCreatorCredits("[]");
            a.setIsHumanCreatedDeclared(Boolean.TRUE.equals(humanCreatedDeclared));
            a.setConventionId(conventionId);
            a.setTags(cleanTags);
            a.setVisibility("PUBLIC");
            a.setModerationStatus(modStatus);
            a.setPublishStatus("PUBLISHED");
            a.setLicenseCode(license);
            a.setNoAiTraining(noAiTraining == null || noAiTraining);
            a.setCommentsDisabled(false);
            a.setLikeCount(0);
            a.setBookmarkCount(0);
            a.setCommentCount(0);
            a.setPublishedAt(now);
            a.setCreatedAt(now);
            a.setUpdatedAt(now);
            artworkMapper.insert(a);

            if ("PENDING".equals(modStatus)) {
                ModerationTask task = new ModerationTask();
                task.setTargetType("ARTWORK");
                task.setTargetId(a.getId());
                task.setStatus("PENDING");
                task.setReason(check.reason() == null || check.reason().isBlank()
                        ? "Pre-publish review" : check.reason());
                task.setCreatedAt(now);
                taskMapper.insert(task);
            }

            ArtworkMedia am = new ArtworkMedia();
            am.setArtworkId(a.getId());
            am.setMediaId(mediaId);
            am.setSortOrder(0);
            am.setCreatedAt(now);
            artworkMediaMapper.insert(am);

            if (albumId != null) {
                AlbumArtwork aa = new AlbumArtwork();
                aa.setAlbumId(albumId);
                aa.setArtworkId(a.getId());
                aa.setSortOrder(i);
                aa.setCreatedAt(now);
                albumArtworkMapper.insert(aa);
            }
            for (Long fid : fursonaIds) {
                Fursona target = fursonaMapper.selectById(fid);
                String claimStatus = resolveClaimStatus(actorId, target.getOwnerUserId());
                ArtworkFursonaTag ft = new ArtworkFursonaTag();
                ft.setArtworkId(a.getId());
                ft.setFursonaId(fid);
                ft.setTaggedByUserId(actorId);
                ft.setClaimStatus(claimStatus);
                ft.setCreatedAt(now);
                if ("APPROVED".equals(claimStatus)) {
                    ft.setReviewedAt(now);
                }
                fursonaTagMapper.insert(ft);
                if ("PENDING".equals(claimStatus) && notificationService != null) {
                    notificationService.notifyUser(target.getOwnerUserId(), actorId,
                            "FURSONA_TAG_REQUEST", "ARTWORK_TAG", ft.getId(),
                            Map.of("artworkId", a.getId(), "fursonaId", fid, "fursonaName", target.getName()));
                }
            }
            for (Long sid : fursuitIds) {
                Fursuit target = fursuitMapper.selectById(sid);
                String claimStatus = resolveClaimStatus(actorId, target.getOwnerUserId());
                ArtworkFursuitTag st = new ArtworkFursuitTag();
                st.setArtworkId(a.getId());
                st.setFursuitId(sid);
                st.setTaggedByUserId(actorId);
                st.setClaimStatus(claimStatus);
                st.setCreatedAt(now);
                if ("APPROVED".equals(claimStatus)) {
                    st.setReviewedAt(now);
                }
                fursuitTagMapper.insert(st);
                if ("PENDING".equals(claimStatus) && notificationService != null) {
                    notificationService.notifyUser(target.getOwnerUserId(), actorId,
                            "FURSUIT_TAG_REQUEST", "ARTWORK_FURSUIT_TAG", st.getId(),
                            Map.of("artworkId", a.getId(), "fursuitId", sid, "fursuitName", target.getName()));
                }
            }
            created.add(a);
        }
        return created;
    }

    private List<String> normalizeTags(List<String> tags) {
        if (tags == null) {
            return List.of();
        }
        if (tags.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tags");
        }
        List<String> cleaned = new ArrayList<>();
        for (String raw : tags) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String tag = safety.sanitizePlainText(raw.trim());
            if (tag.isBlank()) {
                continue;
            }
            if (tag.length() > 32) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Tag too long");
            }
            if (!cleaned.contains(tag)) {
                cleaned.add(tag);
            }
        }
        if (cleaned.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tags");
        }
        return cleaned;
    }

    private String resolveClaimStatus(Long actorId, Long targetOwnerId) {
        if (actorId.equals(targetOwnerId)) {
            return "APPROVED";
        }
        if (privacyMapper != null) {
            UserPrivacySetting setting = privacyMapper.selectById(targetOwnerId);
            if (setting != null && "AUTO_APPROVE".equals(setting.getFursonaTagApproval())) {
                return "APPROVED";
            }
        }
        return "PENDING";
    }
}
