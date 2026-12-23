package com.fuzstar.backend.gallery.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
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
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/artworks")
@Tag(name = "Batch Gallery & Album Import")
public class BatchGalleryController {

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

    public BatchGalleryController(ArtworkMapper artworkMapper,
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

    @PostMapping("/batch-import")
    @RequireFeature(configKey = "feature.batch_import.enabled", penaltyFeature = "CREATE_ARTWORK", blockWhenMuted = true)
    @Transactional
    @Operation(summary = "Batch import uploaded mediaIds into artworks, optional album, and bulk fursona/fursuit tags")
    public ApiResponse<List<Artwork>> batchImport(@Valid @RequestBody BatchImportRequest req,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        if (configService.getBoolean("moderation.require_human_created_declaration")
                && !Boolean.TRUE.equals(req.humanCreatedDeclared())) {
            throw new BusinessException(ErrorCode.HUMAN_DECLARATION_REQUIRED);
        }
        if (req.mediaIds().size() > 30) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Max 30 images per batch import");
        }
        if (req.mediaIds().stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "mediaIds must not contain null");
        }
        Set<Long> uniqueMediaIds = new LinkedHashSet<>(req.mediaIds());
        if (uniqueMediaIds.size() != req.mediaIds().size()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Duplicate mediaIds are not allowed");
        }
        String kind = req.kind() == null ? "CON_PHOTO" : req.kind().trim().toUpperCase();
        if (!List.of("ARTWORK", "FURSUIT_PHOTO", "CON_PHOTO", "REFERENCE_UPDATE").contains(kind)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid artwork kind");
        }
        if (req.titlePrefix() != null && req.titlePrefix().length() > 80) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "titlePrefix too long");
        }
        if (req.description() != null && req.description().length() > 10000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "description too long");
        }
        List<String> cleanTags = normalizeTags(req.tags());
        String cleanTitlePrefix = safety.sanitizePlainText(
                req.titlePrefix() == null || req.titlePrefix().isBlank() ? "Photo" : req.titlePrefix().trim());
        String cleanDescription = safety.sanitizeMarkdownText(req.description() == null ? "" : req.description());
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(
                cleanTitlePrefix + " " + cleanDescription + " " + String.join(" ", cleanTags));
        if (check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
        if (req.albumId() != null) {
            Album album = albumMapper.selectById(req.albumId());
            if (album == null || album.getDeletedAt() != null || !principal.userId().equals(album.getOwnerUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Target album not found or not owned");
            }
        }
        if (req.conventionId() != null) {
            Convention convention = conventionMapper.selectById(req.conventionId());
            if (convention == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Convention not found");
            }
        }
        List<Long> fursonaIds = req.taggedFursonaIds() == null ? List.of() : req.taggedFursonaIds().stream()
                .filter(Objects::nonNull).distinct().toList();
        if (fursonaIds.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tagged fursonas");
        }
        for (Long fid : fursonaIds) {
            Fursona target = fursonaMapper.selectById(fid);
            if (target == null || target.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Tagged fursona not found");
            }
            if (!principal.userId().equals(target.getOwnerUserId())
                    && ("PRIVATE".equals(target.getVisibility()) || "FOLLOWERS_ONLY".equals(target.getVisibility()))) {
                abac.assertCanView(principal.userId(), principal.role(), target.getOwnerUserId(),
                        target.getVisibility(), "APPROVED");
            }
            abac.assertNotBlocked(principal.userId(), target.getOwnerUserId());
        }
        List<Long> fursuitIds = req.taggedFursuitIds() == null ? List.of() : req.taggedFursuitIds().stream()
                .filter(Objects::nonNull).distinct().toList();
        if (fursuitIds.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tagged fursuits");
        }
        for (Long sid : fursuitIds) {
            Fursuit target = fursuitMapper.selectById(sid);
            if (target == null || target.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Tagged fursuit not found");
            }
            if (!principal.userId().equals(target.getOwnerUserId())
                    && ("PRIVATE".equals(target.getVisibility()) || "FOLLOWERS_ONLY".equals(target.getVisibility()))) {
                abac.assertCanView(principal.userId(), principal.role(), target.getOwnerUserId(),
                        target.getVisibility(), "APPROVED");
            }
            abac.assertNotBlocked(principal.userId(), target.getOwnerUserId());
        }

        String license = req.licenseCode() == null || req.licenseCode().isBlank()
                ? "ALL_RIGHTS_RESERVED" : req.licenseCode().trim().toUpperCase();
        boolean preReview = check.decision() == ContentSafetyGateway.Decision.REVIEW
                || "REVIEW_THEN_POST".equals(configService.getString("moderation.mode"));
        String modStatus = preReview ? "PENDING" : "APPROVED";
        OffsetDateTime now = OffsetDateTime.now();

        List<Artwork> created = new ArrayList<>();
        for (int i = 0; i < req.mediaIds().size(); i++) {
            Long mediaId = req.mediaIds().get(i);
            mediaOwnershipGuard.assertOwned(principal.userId(), mediaId);

            Artwork a = new Artwork();
            a.setAuthorUserId(principal.userId());
            a.setKind(kind);
            a.setTitle(cleanTitlePrefix + " #" + (i + 1));
            a.setDescription(cleanDescription);
            a.setCreatorCredits("[]");
            a.setIsHumanCreatedDeclared(Boolean.TRUE.equals(req.humanCreatedDeclared()));
            a.setConventionId(req.conventionId());
            a.setTags(cleanTags);
            a.setVisibility("PUBLIC");
            a.setModerationStatus(modStatus);
            a.setPublishStatus("PUBLISHED");
            a.setLicenseCode(license);
            a.setNoAiTraining(req.noAiTraining() == null || req.noAiTraining());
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

            if (req.albumId() != null) {
                AlbumArtwork aa = new AlbumArtwork();
                aa.setAlbumId(req.albumId());
                aa.setArtworkId(a.getId());
                aa.setSortOrder(i);
                aa.setCreatedAt(now);
                albumArtworkMapper.insert(aa);
            }
            for (Long fid : fursonaIds) {
                Fursona target = fursonaMapper.selectById(fid);
                String claimStatus = resolveClaimStatus(principal.userId(), target.getOwnerUserId());
                ArtworkFursonaTag ft = new ArtworkFursonaTag();
                ft.setArtworkId(a.getId());
                ft.setFursonaId(fid);
                ft.setTaggedByUserId(principal.userId());
                ft.setClaimStatus(claimStatus);
                ft.setCreatedAt(now);
                if ("APPROVED".equals(claimStatus)) {
                    ft.setReviewedAt(now);
                }
                fursonaTagMapper.insert(ft);
                if ("PENDING".equals(claimStatus) && notificationService != null) {
                    notificationService.notifyUser(target.getOwnerUserId(), principal.userId(),
                            "FURSONA_TAG_REQUEST", "ARTWORK_TAG", ft.getId(),
                            Map.of("artworkId", a.getId(), "fursonaId", fid, "fursonaName", target.getName()));
                }
            }
            for (Long sid : fursuitIds) {
                Fursuit target = fursuitMapper.selectById(sid);
                String claimStatus = resolveClaimStatus(principal.userId(), target.getOwnerUserId());
                ArtworkFursuitTag st = new ArtworkFursuitTag();
                st.setArtworkId(a.getId());
                st.setFursuitId(sid);
                st.setTaggedByUserId(principal.userId());
                st.setClaimStatus(claimStatus);
                st.setCreatedAt(now);
                if ("APPROVED".equals(claimStatus)) {
                    st.setReviewedAt(now);
                }
                fursuitTagMapper.insert(st);
                if ("PENDING".equals(claimStatus) && notificationService != null) {
                    notificationService.notifyUser(target.getOwnerUserId(), principal.userId(),
                            "FURSUIT_TAG_REQUEST", "ARTWORK_FURSUIT_TAG", st.getId(),
                            Map.of("artworkId", a.getId(), "fursuitId", sid, "fursuitName", target.getName()));
                }
            }
            created.add(a);
        }
        return ApiResponse.ok(created);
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

    public record BatchImportRequest(
            @NotEmpty List<Long> mediaIds,
            Long albumId,
            Long conventionId,
            String kind,
            String titlePrefix,
            String description,
            List<String> tags,
            String licenseCode,
            Boolean noAiTraining,
            @NotNull Boolean humanCreatedDeclared,
            List<Long> taggedFursonaIds,
            List<Long> taggedFursuitIds
    ) {}
}
