package com.fuzstar.backend.gallery.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.CursorPage;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkFursonaTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMediaMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkFursonaTag;
import com.fuzstar.backend.gallery.model.ArtworkMedia;
import com.fuzstar.backend.gallery.ranking.FeedRankingRouter;
import com.fuzstar.backend.identity.mapper.UserBlockMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.mapper.UserMutedFilterMapper;
import com.fuzstar.backend.social.model.Comment;
import com.fuzstar.backend.social.model.UserMutedFilter;
import com.fuzstar.backend.social.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/artworks")
@Tag(name = "Gallery & @Fursona Claims")
public class ArtworkController {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private final ArtworkMapper artworkMapper;
    private final ArtworkFursonaTagMapper tagMapper;
    private final ArtworkMediaMapper mediaMapper;
    private final FursonaMapper fursonaMapper;
    private final UserPrivacySettingMapper privacyMapper;
    private final UserBlockMapper blockMapper;
    private final ModerationTaskMapper taskMapper;
    private final NotificationService notificationService;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;
    private final DynamicConfigService configService;
    private final UserMutedFilterMapper mutedFilterMapper;
    private final FeedRankingRouter rankingRouter;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;
    @Autowired(required = false)
    private CommentMapper commentMapper;

    public ArtworkController(ArtworkMapper artworkMapper,
                             ArtworkFursonaTagMapper tagMapper,
                             FursonaMapper fursonaMapper,
                             UserPrivacySettingMapper privacyMapper,
                             AbacPolicyEngine abac,
                             SensitiveWordSafetyAdapter safety,
                             DynamicConfigService configService) {
        this(artworkMapper, tagMapper, null, fursonaMapper, privacyMapper, null, null, null, abac, safety, configService, null, null);
    }

    @Autowired
    public ArtworkController(ArtworkMapper artworkMapper,
                             ArtworkFursonaTagMapper tagMapper,
                             ArtworkMediaMapper mediaMapper,
                             FursonaMapper fursonaMapper,
                             UserPrivacySettingMapper privacyMapper,
                             UserBlockMapper blockMapper,
                             ModerationTaskMapper taskMapper,
                             NotificationService notificationService,
                             AbacPolicyEngine abac,
                             SensitiveWordSafetyAdapter safety,
                             DynamicConfigService configService,
                             UserMutedFilterMapper mutedFilterMapper,
                             FeedRankingRouter rankingRouter) {
        this.artworkMapper = artworkMapper;
        this.tagMapper = tagMapper;
        this.mediaMapper = mediaMapper;
        this.fursonaMapper = fursonaMapper;
        this.privacyMapper = privacyMapper;
        this.blockMapper = blockMapper;
        this.taskMapper = taskMapper;
        this.notificationService = notificationService;
        this.abac = abac;
        this.safety = safety;
        this.configService = configService;
        this.mutedFilterMapper = mutedFilterMapper;
        this.rankingRouter = rankingRouter;
    }

    @PostMapping
    @RequireFeature(configKey = "feature.gallery.enabled", penaltyFeature = "CREATE_ARTWORK", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Transactional
    @Operation(summary = "Publish artwork/fursuit photo/con photo (enforces human-created declaration, multi-media & @fursona claims)")
    public ApiResponse<Artwork> create(@Valid @RequestBody CreateArtworkRequest req,
                                       @AuthenticationPrincipal AuthPrincipal principal) {
        String kind = req.kind() == null ? "ARTWORK" : req.kind();
        if (!List.of("ARTWORK", "FURSUIT_PHOTO", "CON_PHOTO", "REFERENCE_UPDATE").contains(kind)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid artwork kind");
        }
        String visibility = req.visibility() == null ? "PUBLIC" : req.visibility();
        if (!List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid artwork visibility");
        }
        List<Long> taggedIds = req.taggedFursonaIds() == null ? List.of() : req.taggedFursonaIds().stream()
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (taggedIds.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tagged fursonas");
        }
        if (req.creatorCreditsJson() != null && !req.creatorCreditsJson().isBlank()) {
            try {
                JsonNode ccNode = JSON_MAPPER.readTree(req.creatorCreditsJson().trim());
                if (!ccNode.isArray()) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "creatorCreditsJson must be a JSON array");
                }
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "creatorCreditsJson must be valid JSON");
            }
        }
        if (configService.getBoolean("moderation.require_human_created_declaration")
                && !Boolean.TRUE.equals(req.humanCreatedDeclared())) {
            throw new BusinessException(ErrorCode.HUMAN_DECLARATION_REQUIRED);
        }
        String cleanTitle = safety.sanitizePlainText(req.title());
        String cleanDesc = safety.sanitizeMarkdownText(req.description());
        List<String> cleanedTags = normalizeTags(req.tags());
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(
                cleanTitle + " " + cleanDesc + " " + String.join(" ", cleanedTags));
        if (check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
        String modMode = configService.getString("moderation.mode");
        String status = (check.decision() == ContentSafetyGateway.Decision.REVIEW || "REVIEW_THEN_POST".equals(modMode))
                ? "PENDING" : "APPROVED";

        Artwork a = new Artwork();
        a.setAuthorUserId(principal.userId());
        a.setKind(kind);
        a.setTitle(cleanTitle);
        a.setDescription(cleanDesc);
        a.setCreatorCredits(req.creatorCreditsJson() == null ? "[]" : req.creatorCreditsJson());
        a.setIsHumanCreatedDeclared(Boolean.TRUE.equals(req.humanCreatedDeclared()));
        a.setConventionId(req.conventionId());
        a.setTags(cleanedTags);
        a.setVisibility(visibility);
        a.setModerationStatus(status);
        String pubStatus = req.publishStatus() == null ? "PUBLISHED" : req.publishStatus().trim().toUpperCase();
        if (!List.of("DRAFT", "SCHEDULED", "PUBLISHED").contains(pubStatus)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid publishStatus");
        }
        if ("SCHEDULED".equals(pubStatus) && req.scheduledPublishAt() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "scheduledPublishAt is required for SCHEDULED status");
        }
        String license = req.licenseCode() == null || req.licenseCode().isBlank()
                ? "ALL_RIGHTS_RESERVED" : req.licenseCode().trim().toUpperCase();
        a.setPublishStatus(pubStatus);
        a.setScheduledPublishAt(req.scheduledPublishAt());
        a.setLicenseCode(license);
        a.setNoAiTraining(req.noAiTraining() == null || req.noAiTraining());
        a.setCommentsDisabled(false);
        a.setLikeCount(0);
        a.setBookmarkCount(0);
        a.setCommentCount(0);
        OffsetDateTime now = OffsetDateTime.now();
        a.setPublishedAt("PUBLISHED".equals(pubStatus) ? now : null);
        a.setCreatedAt(now);
        a.setUpdatedAt(now);
        artworkMapper.insert(a);

        if (mediaMapper != null && req.mediaIds() != null) {
            for (int i = 0; i < req.mediaIds().size(); i++) {
                if (mediaOwnershipGuard != null) {
                    mediaOwnershipGuard.assertOwned(principal.userId(), req.mediaIds().get(i));
                }
                ArtworkMedia am = new ArtworkMedia();
                am.setArtworkId(a.getId());
                am.setMediaId(req.mediaIds().get(i));
                am.setSortOrder(i);
                am.setCreatedAt(now);
                mediaMapper.insert(am);
            }
        }

        if ("PENDING".equals(status) && taskMapper != null) {
            ModerationTask task = new ModerationTask();
            task.setTargetType("ARTWORK");
            task.setTargetId(a.getId());
            task.setStatus("PENDING");
            task.setReason(check.reason() == null || check.reason().isBlank() ? "Pre-publish review" : check.reason());
            task.setCreatedAt(now);
            taskMapper.insert(task);
        }

        if (!taggedIds.isEmpty()) {
            for (Long fursonaId : taggedIds) {
                Fursona target = fursonaMapper.selectById(fursonaId);
                if (target == null || target.getDeletedAt() != null) {
                    continue;
                }
                if (!principal.userId().equals(target.getOwnerUserId())
                        && ("PRIVATE".equals(target.getVisibility()) || "FOLLOWERS_ONLY".equals(target.getVisibility()))
                        && !abac.canView(principal.userId(), principal.role(), target.getOwnerUserId(),
                        target.getVisibility(), "APPROVED")) {
                    continue;
                }
                abac.assertNotBlocked(principal.userId(), target.getOwnerUserId());
                String claimStatus = resolveClaimStatus(principal.userId(), target.getOwnerUserId());
                ArtworkFursonaTag tag = new ArtworkFursonaTag();
                tag.setArtworkId(a.getId());
                tag.setFursonaId(fursonaId);
                tag.setTaggedByUserId(principal.userId());
                tag.setClaimStatus(claimStatus);
                tag.setCreatedAt(now);
                if ("APPROVED".equals(claimStatus)) {
                    tag.setReviewedAt(now);
                }
                tagMapper.insert(tag);

                if ("PENDING".equals(claimStatus) && notificationService != null) {
                    notificationService.notifyUser(target.getOwnerUserId(), principal.userId(),
                            "FURSONA_TAG_REQUEST", "ARTWORK_TAG", tag.getId(),
                            Map.of("artworkId", a.getId(), "fursonaId", fursonaId, "fursonaName", target.getName()));
                }
            }
        }
        return ApiResponse.ok(a);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get artwork detail with ordered media IDs and approved fursona tags")
    public ApiResponse<Map<String, Object>> getDetail(@PathVariable Long id,
                                                      @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork a = artworkMapper.selectById(id);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanViewArtwork(viewerId, role, a.getAuthorUserId(), a.getVisibility(),
                a.getModerationStatus(), a.getPublishStatus());

        List<Long> mediaIds = mediaMapper == null ? List.of() :
                mediaMapper.selectList(new LambdaQueryWrapper<ArtworkMedia>()
                                .eq(ArtworkMedia::getArtworkId, id)
                                .orderByAsc(ArtworkMedia::getSortOrder))
                        .stream().map(ArtworkMedia::getMediaId).toList();
        List<ArtworkFursonaTag> tags = tagMapper.selectList(new LambdaQueryWrapper<ArtworkFursonaTag>()
                .eq(ArtworkFursonaTag::getArtworkId, id)
                .eq(ArtworkFursonaTag::getClaimStatus, "APPROVED"));

        return ApiResponse.ok(Map.of(
                "artwork", a,
                "mediaIds", mediaIds,
                "fursonaTags", tags
        ));
    }

    @PutMapping("/{id}")
    @RequireFeature(configKey = "feature.gallery.enabled", penaltyFeature = "CREATE_ARTWORK", blockWhenMuted = true)
    public ApiResponse<Artwork> update(@PathVariable Long id,
                                       @Valid @RequestBody UpdateArtworkRequest req,
                                       @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork a = artworkMapper.selectById(id);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!a.getAuthorUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this artwork");
        }
        if (req.visibility() != null && !List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(req.visibility())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid artwork visibility");
        }
        if (req.creatorCreditsJson() != null && !req.creatorCreditsJson().isBlank()) {
            try {
                JsonNode credits = JSON_MAPPER.readTree(req.creatorCreditsJson().trim());
                if (!credits.isArray()) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "creatorCreditsJson must be a JSON array");
                }
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "creatorCreditsJson must be valid JSON");
            }
        }
        boolean contentChanged = false;
        if (req.title() != null && !req.title().isBlank()) {
            String cleanTitle = safety.sanitizePlainText(req.title());
            if (!cleanTitle.equals(a.getTitle())) contentChanged = true;
            a.setTitle(cleanTitle);
        }
        if (req.description() != null) {
            String cleanDesc = safety.sanitizeMarkdownText(req.description());
            if (!cleanDesc.equals(a.getDescription())) contentChanged = true;
            a.setDescription(cleanDesc);
        }
        if (req.creatorCreditsJson() != null) a.setCreatorCredits(req.creatorCreditsJson());
        if (req.tags() != null) {
            List<String> normalizedTags = normalizeTags(req.tags());
            if (!normalizedTags.equals(a.getTags())) contentChanged = true;
            a.setTags(normalizedTags);
        }
        if (contentChanged) {
            ContentSafetyGateway.SafetyCheckResult check = safety.checkText(
                    a.getTitle() + " " + (a.getDescription() == null ? "" : a.getDescription())
                            + " " + String.join(" ", a.getTags() == null ? List.of() : a.getTags()));
            if (check.decision() == ContentSafetyGateway.Decision.BLOCK) {
                throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
            }
            String modMode = configService.getString("moderation.mode");
            if (check.decision() == ContentSafetyGateway.Decision.REVIEW
                    || "REVIEW_THEN_POST".equals(modMode)) {
                a.setModerationStatus("PENDING");
                if (taskMapper != null) {
                    ModerationTask task = new ModerationTask();
                    task.setTargetType("ARTWORK");
                    task.setTargetId(a.getId());
                    task.setStatus("PENDING");
                    task.setReason(check.reason() == null || check.reason().isBlank()
                            ? "Post-edit re-review" : check.reason());
                    task.setCreatedAt(OffsetDateTime.now());
                    taskMapper.insert(task);
                }
            }
        }
        if (req.visibility() != null) a.setVisibility(req.visibility());
        a.setUpdatedAt(OffsetDateTime.now());
        artworkMapper.updateById(a);
        return ApiResponse.ok(a);
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork a = artworkMapper.selectById(id);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!a.getAuthorUserId().equals(principal.userId()) && !"ADMIN".equals(principal.role())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to delete this artwork");
        }
        a.setDeletedAt(OffsetDateTime.now());
        a.setUpdatedAt(OffsetDateTime.now());
        artworkMapper.updateById(a);
        return ApiResponse.ok();
    }

    @GetMapping
    @RequireFeature(configKey = "feature.gallery.enabled")
    @Operation(summary = "Cursor-paginated public artworks feed (chronological, no personalized algorithm)")
    public ApiResponse<CursorPage<Artwork>> feed(@RequestParam(required = false) Long conventionId,
                                                 @RequestParam(required = false) String kind,
                                                 @RequestParam(required = false) Long cursor,
                                                 @RequestParam(defaultValue = "20") int limit,
                                                 @AuthenticationPrincipal AuthPrincipal principal) {
        int safeLimit = Math.max(1, Math.min(50, limit));
        LambdaQueryWrapper<Artwork> q = new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .eq(conventionId != null, Artwork::getConventionId, conventionId)
                .eq(kind != null && !kind.isBlank(), Artwork::getKind, kind)
                .lt(cursor != null, Artwork::getId, cursor)
                .orderByDesc(Artwork::getId)
                .last("LIMIT " + (safeLimit + 1));

        List<Artwork> rows = artworkMapper.selectList(q);
        boolean hasMore = rows.size() > safeLimit;
        List<Artwork> page = hasMore ? rows.subList(0, safeLimit) : rows;
        Long rawLastId = page.isEmpty() ? null : page.get(page.size() - 1).getId();
        if (principal != null && blockMapper != null) {
            List<Long> blocked = blockMapper.findBlockedIds(principal.userId());
            if (!blocked.isEmpty()) {
                page = page.stream().filter(a -> !blocked.contains(a.getAuthorUserId())).toList();
            }
        }
        if (principal != null && mutedFilterMapper != null) {
            List<UserMutedFilter> muted = mutedFilterMapper.selectList(new LambdaQueryWrapper<UserMutedFilter>()
                    .eq(UserMutedFilter::getUserId, principal.userId()));
            if (!muted.isEmpty()) {
                page = page.stream().filter(a -> !isMuted(a, muted)).toList();
            }
        }
        if (rankingRouter != null) {
            page = rankingRouter.rank(page, principal == null ? null : principal.userId());
        }
        String nextCursor = (hasMore && rawLastId != null) ? String.valueOf(rawLastId) : null;
        return ApiResponse.ok(CursorPage.of(page, nextCursor, hasMore));
    }

    private boolean isMuted(Artwork a, List<UserMutedFilter> filters) {
        for (UserMutedFilter f : filters) {
            String val = f.getFilterValue() == null ? "" : f.getFilterValue().toLowerCase();
            if (val.isEmpty()) continue;
            if ("TAG".equals(f.getFilterType()) && a.getTags() != null
                    && a.getTags().stream().anyMatch(t -> t != null && t.equalsIgnoreCase(val))) {
                return true;
            }
            if ("KEYWORD".equals(f.getFilterType())) {
                String text = ((a.getTitle() == null ? "" : a.getTitle()) + " "
                        + (a.getDescription() == null ? "" : a.getDescription())).toLowerCase();
                if (text.contains(val)) {
                    return true;
                }
            }
        }
        return false;
    }

    @PostMapping("/claims/{claimId}/review")
    @Operation(summary = "Fursona owner approves or rejects an @fursona tag claim")
    public ApiResponse<ArtworkFursonaTag> reviewClaim(@PathVariable Long claimId,
                                                      @Valid @RequestBody ReviewClaimRequest req,
                                                      @AuthenticationPrincipal AuthPrincipal principal) {
        ArtworkFursonaTag tag = tagMapper.selectById(claimId);
        if (tag == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Claim not found");
        }
        if (!"PENDING".equals(tag.getClaimStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Claim has already been reviewed");
        }
        Fursona f = fursonaMapper.selectById(tag.getFursonaId());
        if (f == null || !f.getOwnerUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only fursona owner can review this claim");
        }
        tag.setClaimStatus(req.approve() ? "APPROVED" : "REJECTED");
        tag.setReviewedAt(OffsetDateTime.now());
        tagMapper.updateById(tag);

        if (req.approve() && notificationService != null) {
            notificationService.notifyUser(tag.getTaggedByUserId(), principal.userId(),
                    "FURSONA_TAG_APPROVED", "ARTWORK", tag.getArtworkId(),
                    Map.of("fursonaId", f.getId(), "fursonaName", f.getName()));
        }
        return ApiResponse.ok(tag);
    }

    private String resolveClaimStatus(Long authorId, Long ownerId) {
        if (authorId.equals(ownerId)) {
            return "APPROVED";
        }
        UserPrivacySetting setting = privacyMapper.selectById(ownerId);
        if (setting != null && "AUTO_APPROVE".equals(setting.getFursonaTagApproval())) {
            return "APPROVED";
        }
        return "PENDING";
    }

    @GetMapping("/drafts")
    @Operation(summary = "List current user's draft and scheduled artworks")
    public ApiResponse<List<Artwork>> listDrafts(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getAuthorUserId, principal.userId())
                .in(Artwork::getPublishStatus, List.of("DRAFT", "SCHEDULED"))
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getUpdatedAt)));
    }

    @PostMapping("/{id}/publish")
    @Operation(summary = "Publish a draft or scheduled artwork immediately")
    public ApiResponse<Artwork> publishNow(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork a = artworkMapper.selectById(id);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!a.getAuthorUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this artwork");
        }
        OffsetDateTime now = OffsetDateTime.now();
        a.setPublishStatus("PUBLISHED");
        a.setScheduledPublishAt(null);
        a.setPublishedAt(now);
        a.setUpdatedAt(now);
        artworkMapper.updateById(a);
        return ApiResponse.ok(a);
    }

    @PutMapping("/{id}/comments-settings")
    @Operation(summary = "Toggle comments on/off or pin a comment on an artwork")
    public ApiResponse<Artwork> updateCommentSettings(@PathVariable Long id,
                                                      @RequestBody CommentSettingsRequest req,
                                                      @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork a = artworkMapper.selectById(id);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!a.getAuthorUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this artwork");
        }
        if (req.commentsDisabled() != null) a.setCommentsDisabled(req.commentsDisabled());
        if (req.pinnedCommentId() != null) {
            if (req.pinnedCommentId() <= 0) {
                a.setPinnedCommentId(null);
            } else {
                if (commentMapper != null) {
                    Comment pinned = commentMapper.selectById(req.pinnedCommentId());
                    if (pinned == null || pinned.getDeletedAt() != null
                            || !id.equals(pinned.getArtworkId())
                            || !"APPROVED".equals(pinned.getModerationStatus())) {
                        throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                                "Pinned comment must belong to this artwork and be visible");
                    }
                }
                a.setPinnedCommentId(req.pinnedCommentId());
            }
        }
        a.setUpdatedAt(OffsetDateTime.now());
        artworkMapper.updateById(a);
        return ApiResponse.ok(a);
    }

    private List<String> normalizeTags(List<String> tags) {
        if (tags == null) {
            return List.of();
        }
        if (tags.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tags");
        }
        List<String> cleaned = new java.util.ArrayList<>();
        for (String raw : tags) {
            if (raw == null || raw.isBlank()) continue;
            String tag = safety.sanitizePlainText(raw.trim());
            if (tag.isBlank()) continue;
            if (tag.length() > 32) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Tag too long");
            }
            if (!cleaned.contains(tag)) cleaned.add(tag);
        }
        if (cleaned.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tags");
        }
        return cleaned;
    }

    public record CreateArtworkRequest(
            String kind,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 10000) String description,
            @Size(max = 4000) String creatorCreditsJson,
            @NotNull Boolean humanCreatedDeclared,
            Long conventionId,
            @Size(max = 20) List<String> tags,
            String visibility,
            @Size(max = 20) List<Long> taggedFursonaIds,
            @Size(max = 30) List<Long> mediaIds,
            String publishStatus,
            OffsetDateTime scheduledPublishAt,
            String licenseCode,
            Boolean noAiTraining
    ) {
        public CreateArtworkRequest(String kind, String title, String description, String creatorCreditsJson,
                                    Boolean humanCreatedDeclared, Long conventionId, List<String> tags,
                                    String visibility, List<Long> taggedFursonaIds, List<Long> mediaIds) {
            this(kind, title, description, creatorCreditsJson, humanCreatedDeclared, conventionId,
                    tags, visibility, taggedFursonaIds, mediaIds, null, null, null, null);
        }
    }

    public record CommentSettingsRequest(Boolean commentsDisabled, Long pinnedCommentId) {}

    public record UpdateArtworkRequest(
            @Size(max = 200) String title,
            @Size(max = 10000) String description,
            @Size(max = 4000) String creatorCreditsJson,
            @Size(max = 20) List<String> tags,
            String visibility
    ) {}

    public record ReviewClaimRequest(@NotNull Boolean approve) {}
}
