package com.fuzstar.backend.gallery.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.CursorPage;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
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
import com.fuzstar.backend.recommendation.service.RecommendationEngineService;
import com.fuzstar.backend.recommendation.service.RecommendationEngineService.CandidateItem;
import com.fuzstar.backend.recommendation.service.RecommendationEngineService.ScoredCandidate;
import com.fuzstar.backend.identity.mapper.UserBlockMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.mapper.UserMutedFilterMapper;
import com.fuzstar.backend.social.model.Comment;
import com.fuzstar.backend.social.model.UserMutedFilter;
import com.fuzstar.backend.social.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class ArtworkService {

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
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private RecommendationEngineService recommendationEngineService;
    @Autowired
    private MediaOwnershipGuard mediaOwnershipGuard;
    @Autowired(required = false)
    private CommentMapper commentMapper;

    public ArtworkService(ArtworkMapper artworkMapper,
                          ArtworkFursonaTagMapper tagMapper,
                          FursonaMapper fursonaMapper,
                          UserPrivacySettingMapper privacyMapper,
                          AbacPolicyEngine abac,
                          SensitiveWordSafetyAdapter safety,
                          DynamicConfigService configService) {
        this(artworkMapper, tagMapper, null, fursonaMapper, privacyMapper, null, null, null, abac, safety, configService, null, null);
    }

    @Autowired
    public ArtworkService(ArtworkMapper artworkMapper,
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

    @Transactional
    public Artwork create(Long actorId, String actorRole,
                          String rawKind, String title, String description, String creatorCreditsJson,
                          Boolean humanCreatedDeclared, Long conventionId, List<String> tags,
                          String rawVisibility, List<Long> taggedFursonaIds, List<Long> mediaIds,
                          String rawPublishStatus, OffsetDateTime scheduledPublishAt,
                          String licenseCode, Boolean noAiTraining) {
        String kind = rawKind == null ? "ARTWORK" : rawKind;
        if (!List.of("ARTWORK", "FURSUIT_PHOTO", "CON_PHOTO", "REFERENCE_UPDATE").contains(kind)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid artwork kind");
        }
        String visibility = rawVisibility == null ? "PUBLIC" : rawVisibility;
        if (!List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid artwork visibility");
        }
        List<Long> taggedIds = taggedFursonaIds == null ? List.of() : taggedFursonaIds.stream()
                .filter(Objects::nonNull).distinct().toList();
        if (taggedIds.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tagged fursonas");
        }
        if (creatorCreditsJson != null && !creatorCreditsJson.isBlank()) {
            try {
                JsonNode ccNode = JSON_MAPPER.readTree(creatorCreditsJson.trim());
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
                && !Boolean.TRUE.equals(humanCreatedDeclared)) {
            throw new BusinessException(ErrorCode.HUMAN_DECLARATION_REQUIRED);
        }
        String cleanTitle = safety.sanitizePlainText(title);
        String cleanDesc = safety.sanitizeMarkdownText(description);
        List<String> cleanedTags = normalizeTags(tags);
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(
                cleanTitle + " " + cleanDesc + " " + String.join(" ", cleanedTags));
        if (check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
        String modMode = configService.getString("moderation.mode");
        String status = (check.decision() == ContentSafetyGateway.Decision.REVIEW || "REVIEW_THEN_POST".equals(modMode))
                ? "PENDING" : "APPROVED";

        Artwork a = new Artwork();
        a.setAuthorUserId(actorId);
        a.setKind(kind);
        a.setTitle(cleanTitle);
        a.setDescription(cleanDesc);
        a.setCreatorCredits(creatorCreditsJson == null ? "[]" : creatorCreditsJson);
        a.setIsHumanCreatedDeclared(Boolean.TRUE.equals(humanCreatedDeclared));
        a.setConventionId(conventionId);
        a.setTags(cleanedTags);
        a.setVisibility(visibility);
        a.setModerationStatus(status);
        String pubStatus = rawPublishStatus == null ? "PUBLISHED" : rawPublishStatus.trim().toUpperCase();
        if (!List.of("DRAFT", "SCHEDULED", "PUBLISHED").contains(pubStatus)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid publishStatus");
        }
        if ("SCHEDULED".equals(pubStatus) && scheduledPublishAt == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "scheduledPublishAt is required for SCHEDULED status");
        }
        String license = licenseCode == null || licenseCode.isBlank()
                ? "ALL_RIGHTS_RESERVED" : licenseCode.trim().toUpperCase();
        a.setPublishStatus(pubStatus);
        a.setScheduledPublishAt(scheduledPublishAt);
        a.setLicenseCode(license);
        a.setNoAiTraining(noAiTraining == null || noAiTraining);
        a.setCommentsDisabled(false);
        a.setLikeCount(0);
        a.setBookmarkCount(0);
        a.setCommentCount(0);
        OffsetDateTime now = OffsetDateTime.now();
        a.setPublishedAt("PUBLISHED".equals(pubStatus) ? now : null);
        a.setCreatedAt(now);
        a.setUpdatedAt(now);
        artworkMapper.insert(a);

        if (mediaMapper != null && mediaIds != null) {
            for (int i = 0; i < mediaIds.size(); i++) {
                if (mediaOwnershipGuard != null) {
                    mediaOwnershipGuard.assertOwned(actorId, mediaIds.get(i));
                }
                ArtworkMedia am = new ArtworkMedia();
                am.setArtworkId(a.getId());
                am.setMediaId(mediaIds.get(i));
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
                if (!actorId.equals(target.getOwnerUserId())
                        && ("PRIVATE".equals(target.getVisibility()) || "FOLLOWERS_ONLY".equals(target.getVisibility()))
                        && !abac.canView(actorId, actorRole, target.getOwnerUserId(),
                        target.getVisibility(), "APPROVED")) {
                    continue;
                }
                abac.assertNotBlocked(actorId, target.getOwnerUserId());
                String claimStatus = resolveClaimStatus(actorId, target.getOwnerUserId());
                ArtworkFursonaTag tag = new ArtworkFursonaTag();
                tag.setArtworkId(a.getId());
                tag.setFursonaId(fursonaId);
                tag.setTaggedByUserId(actorId);
                tag.setClaimStatus(claimStatus);
                tag.setCreatedAt(now);
                if ("APPROVED".equals(claimStatus)) {
                    tag.setReviewedAt(now);
                }
                tagMapper.insert(tag);

                if ("PENDING".equals(claimStatus) && notificationService != null) {
                    notificationService.notifyUser(target.getOwnerUserId(), actorId,
                            "FURSONA_TAG_REQUEST", "ARTWORK_TAG", tag.getId(),
                            Map.of("artworkId", a.getId(), "fursonaId", fursonaId, "fursonaName", target.getName()));
                }
            }
        }
        return a;
    }

    public Map<String, Object> getDetail(Long id, Long viewerId, String role) {
        Artwork a = artworkMapper.selectById(id);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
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

        return Map.of(
                "artwork", a,
                "mediaIds", mediaIds,
                "fursonaTags", tags
        );
    }

    public Artwork update(Long id, Long actorId,
                          String title, String description, String creatorCreditsJson,
                          List<String> tags, String visibility) {
        Artwork a = artworkMapper.selectById(id);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!a.getAuthorUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this artwork");
        }
        if (visibility != null && !List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid artwork visibility");
        }
        if (creatorCreditsJson != null && !creatorCreditsJson.isBlank()) {
            try {
                JsonNode credits = JSON_MAPPER.readTree(creatorCreditsJson.trim());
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
        if (title != null && !title.isBlank()) {
            String cleanTitle = safety.sanitizePlainText(title);
            if (!cleanTitle.equals(a.getTitle())) contentChanged = true;
            a.setTitle(cleanTitle);
        }
        if (description != null) {
            String cleanDesc = safety.sanitizeMarkdownText(description);
            if (!cleanDesc.equals(a.getDescription())) contentChanged = true;
            a.setDescription(cleanDesc);
        }
        if (creatorCreditsJson != null) a.setCreatorCredits(creatorCreditsJson);
        if (tags != null) {
            List<String> normalizedTags = normalizeTags(tags);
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
        if (visibility != null) a.setVisibility(visibility);
        a.setUpdatedAt(OffsetDateTime.now());
        artworkMapper.updateById(a);
        return a;
    }

    public void delete(Long id, Long actorId, String actorRole) {
        Artwork a = artworkMapper.selectById(id);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!a.getAuthorUserId().equals(actorId) && !"ADMIN".equals(actorRole)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to delete this artwork");
        }
        a.setDeletedAt(OffsetDateTime.now());
        a.setUpdatedAt(OffsetDateTime.now());
        artworkMapper.updateById(a);
    }

    public CursorPage<Artwork> feed(Long conventionId, String kind, Long cursor, int limit, Long viewerId) {
        return feed(conventionId, kind, cursor, limit, viewerId, false);
    }

    public CursorPage<Artwork> feed(Long conventionId, String kind, Long cursor, int limit, Long viewerId, boolean chronologicalOptOut) {
        int safeLimit = Math.max(1, Math.min(50, limit));
        List<Long> blocked = (viewerId != null && blockMapper != null)
                ? blockMapper.findBlockedIds(viewerId) : List.of();
        List<UserMutedFilter> muted = (viewerId != null && mutedFilterMapper != null)
                ? mutedFilterMapper.selectList(new LambdaQueryWrapper<UserMutedFilter>()
                        .eq(UserMutedFilter::getUserId, viewerId))
                : List.of();

        boolean useRecEngine = recommendationEngineService != null && !chronologicalOptOut
                && !"CHRONOLOGICAL".equalsIgnoreCase(recommendationEngineService.resolveStrategy(viewerId, false));
        int targetRecall = useRecEngine ? Math.max(safeLimit * 3, 90) : safeLimit;

        List<Artwork> collected = new java.util.ArrayList<>();
        Long scanCursor = cursor;
        boolean dbHasMore = false;
        int hops = 0;

        // Multi-hop scan prevents post-filtering (muted tags/keywords) from returning empty pages while more rows exist
        while (collected.size() < targetRecall && hops < 4) {
            hops++;
            int batchSize = (targetRecall - collected.size()) + 1;
            LambdaQueryWrapper<Artwork> q = new LambdaQueryWrapper<Artwork>()
                    .eq(Artwork::getVisibility, "PUBLIC")
                    .eq(Artwork::getModerationStatus, "APPROVED")
                    .eq(Artwork::getPublishStatus, "PUBLISHED")
                    .isNull(Artwork::getDeletedAt)
                    .eq(conventionId != null, Artwork::getConventionId, conventionId)
                    .eq(kind != null && !kind.isBlank(), Artwork::getKind, kind)
                    .notIn(blocked != null && !blocked.isEmpty(), Artwork::getAuthorUserId, blocked)
                    .lt(scanCursor != null, Artwork::getId, scanCursor)
                    .orderByDesc(Artwork::getId)
                    .last("LIMIT " + batchSize);

            List<Artwork> rows = artworkMapper.selectList(q);
            if (rows == null || rows.isEmpty()) {
                dbHasMore = false;
                break;
            }
            dbHasMore = rows.size() >= batchSize;
            List<Artwork> slice = dbHasMore ? rows.subList(0, batchSize - 1) : rows;
            scanCursor = slice.get(slice.size() - 1).getId();

            for (Artwork a : slice) {
                if (muted == null || muted.isEmpty() || !isMuted(a, muted)) {
                    collected.add(a);
                }
            }
            if (!dbHasMore) {
                break;
            }
        }

        boolean hasMore = dbHasMore || collected.size() > safeLimit;
        Long nextCursorId = scanCursor;

        List<Artwork> page;
        if (useRecEngine && !collected.isEmpty()) {
            java.util.Map<Long, Artwork> byId = new java.util.LinkedHashMap<>();
            List<CandidateItem> cands = new java.util.ArrayList<>(collected.size());
            for (Artwork a : collected) {
                byId.put(a.getId(), a);
                cands.add(new CandidateItem(
                        a.getId(),
                        a.getAuthorUserId(),
                        a.getLikeCount() == null ? 0 : a.getLikeCount(),
                        a.getCommentCount() == null ? 0 : a.getCommentCount(),
                        a.getBookmarkCount() == null ? 0 : a.getBookmarkCount(),
                        a.getTags(),
                        a.getPublishedAt() != null ? a.getPublishedAt() : a.getCreatedAt()
                ));
            }
            List<ScoredCandidate> ranked = recommendationEngineService.rankCandidates(viewerId, false, cands);
            page = ranked.stream()
                    .map(sc -> byId.get(sc.itemId()))
                    .filter(java.util.Objects::nonNull)
                    .limit(safeLimit)
                    .toList();
            if (!collected.isEmpty() && collected.size() > safeLimit) {
                // Advance cursor monotonically based on chronological scan window
                int cursorIdx = Math.min(safeLimit - 1, collected.size() - 1);
                nextCursorId = collected.get(cursorIdx).getId();
            }
        } else {
            page = collected.size() > safeLimit ? collected.subList(0, safeLimit) : collected;
            if (!page.isEmpty()) {
                nextCursorId = page.get(page.size() - 1).getId();
            }
            if (!chronologicalOptOut && rankingRouter != null) {
                page = rankingRouter.rank(page, viewerId);
            }
        }

        String nextCursor = (hasMore && nextCursorId != null) ? String.valueOf(nextCursorId) : null;
        return CursorPage.of(page, nextCursor, hasMore);
    }

    public ArtworkFursonaTag reviewClaim(Long claimId, boolean approve, Long actorId) {
        ArtworkFursonaTag tag = tagMapper.selectById(claimId);
        if (tag == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Claim not found");
        }
        if (!"PENDING".equals(tag.getClaimStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Claim has already been reviewed");
        }
        Fursona f = fursonaMapper.selectById(tag.getFursonaId());
        if (f == null || !f.getOwnerUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only fursona owner can review this claim");
        }
        tag.setClaimStatus(approve ? "APPROVED" : "REJECTED");
        tag.setReviewedAt(OffsetDateTime.now());
        tagMapper.updateById(tag);

        if (approve && notificationService != null) {
            notificationService.notifyUser(tag.getTaggedByUserId(), actorId,
                    "FURSONA_TAG_APPROVED", "ARTWORK", tag.getArtworkId(),
                    Map.of("fursonaId", f.getId(), "fursonaName", f.getName()));
        }
        return tag;
    }

    public List<Artwork> listDrafts(Long userId) {
        return artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getAuthorUserId, userId)
                .in(Artwork::getPublishStatus, List.of("DRAFT", "SCHEDULED"))
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getUpdatedAt));
    }

    public Artwork publishNow(Long id, Long actorId) {
        Artwork a = artworkMapper.selectById(id);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!a.getAuthorUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this artwork");
        }
        OffsetDateTime now = OffsetDateTime.now();
        a.setPublishStatus("PUBLISHED");
        a.setScheduledPublishAt(null);
        a.setPublishedAt(now);
        a.setUpdatedAt(now);
        artworkMapper.updateById(a);
        return a;
    }

    public Artwork updateCommentSettings(Long id, Long actorId, Boolean commentsDisabled, Long pinnedCommentId) {
        Artwork a = artworkMapper.selectById(id);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!a.getAuthorUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this artwork");
        }
        if (commentsDisabled != null) a.setCommentsDisabled(commentsDisabled);
        if (pinnedCommentId != null) {
            if (pinnedCommentId <= 0) {
                a.setPinnedCommentId(null);
            } else {
                if (commentMapper != null) {
                    Comment pinned = commentMapper.selectById(pinnedCommentId);
                    if (pinned == null || pinned.getDeletedAt() != null
                            || !id.equals(pinned.getArtworkId())
                            || !"APPROVED".equals(pinned.getModerationStatus())) {
                        throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                                "Pinned comment must belong to this artwork and be visible");
                    }
                }
                a.setPinnedCommentId(pinnedCommentId);
            }
        }
        a.setUpdatedAt(OffsetDateTime.now());
        artworkMapper.updateById(a);
        return a;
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

    private List<String> normalizeTags(List<String> tags) {
        if (tags == null) {
            return List.of();
        }
        if (tags.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tags");
        }
        List<String> cleaned = new ArrayList<>();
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
}
