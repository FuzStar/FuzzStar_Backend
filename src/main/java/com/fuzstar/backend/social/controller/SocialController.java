package com.fuzstar.backend.social.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.engagement.service.CommunityInteractionService;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.mapper.ArtworkInteractionMapper;
import com.fuzstar.backend.social.mapper.CommentLikeMapper;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import com.fuzstar.backend.social.model.Comment;
import com.fuzstar.backend.social.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/social")
@Tag(name = "Social (Light Public Interactions - Restricted Icebreaker DM)")
public class SocialController {

    private final UserFollowMapper followMapper;
    private final CommentMapper commentMapper;
    private final ArtworkInteractionMapper interactionMapper;
    private final ArtworkMapper artworkMapper;
    private final ModerationTaskMapper taskMapper;
    private final NotificationService notificationService;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;
    private final DynamicConfigService configService;

    @Autowired(required = false)
    private UserMapper userMapper;
    @Autowired(required = false)
    private CommentLikeMapper commentLikeMapper;
    @Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher applicationEventPublisher;

    public SocialController(UserFollowMapper followMapper,
                            CommentMapper commentMapper,
                            ArtworkInteractionMapper interactionMapper,
                            ArtworkMapper artworkMapper,
                            ModerationTaskMapper taskMapper,
                            NotificationService notificationService,
                            AbacPolicyEngine abac,
                            SensitiveWordSafetyAdapter safety,
                            DynamicConfigService configService) {
        this.followMapper = followMapper;
        this.commentMapper = commentMapper;
        this.interactionMapper = interactionMapper;
        this.artworkMapper = artworkMapper;
        this.taskMapper = taskMapper;
        this.notificationService = notificationService;
        this.abac = abac;
        this.safety = safety;
        this.configService = configService;
    }

    @PostMapping("/follows/{targetUserId}")
    @RequireFeature(configKey = "feature.social.enabled", penaltyFeature = "FOLLOW")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<Void> follow(@PathVariable Long targetUserId, @AuthenticationPrincipal AuthPrincipal principal) {
        if (principal.userId().equals(targetUserId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Cannot follow yourself");
        }
        abac.assertNotBlocked(principal.userId(), targetUserId);
        if (followMapper.follow(principal.userId(), targetUserId) > 0) {
            notificationService.notifyUser(targetUserId, principal.userId(), "FOLLOW", "USER", principal.userId(), Map.of());
            if (applicationEventPublisher != null) {
                applicationEventPublisher.publishEvent(
                        new com.fuzstar.backend.dm.service.DirectMessageService.DmFollowBackEvent(
                                principal.userId(), targetUserId));
            }
        }
        return ApiResponse.ok();
    }

    @DeleteMapping("/follows/{targetUserId}")
    public ApiResponse<Void> unfollow(@PathVariable Long targetUserId, @AuthenticationPrincipal AuthPrincipal principal) {
        followMapper.unfollow(principal.userId(), targetUserId);
        return ApiResponse.ok();
    }

    @PostMapping("/artworks/{artworkId}/like")
    @RequireFeature(configKey = "feature.social.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Transactional
    public ApiResponse<Void> like(@PathVariable Long artworkId, @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork a = artworkMapper.selectById(artworkId);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        abac.assertCanViewArtwork(principal.userId(), principal.role(), a.getAuthorUserId(), a.getVisibility(),
                a.getModerationStatus(), a.getPublishStatus());
        if (interactionMapper.insertLike(principal.userId(), artworkId) > 0) {
            interactionMapper.adjustLikeCount(artworkId, 1);
            notificationService.notifyUser(a.getAuthorUserId(), principal.userId(), "LIKE", "ARTWORK", artworkId, Map.of());
        }
        return ApiResponse.ok();
    }

    @DeleteMapping("/artworks/{artworkId}/like")
    @Transactional
    public ApiResponse<Void> unlike(@PathVariable Long artworkId, @AuthenticationPrincipal AuthPrincipal principal) {
        if (interactionMapper.deleteLike(principal.userId(), artworkId) > 0) {
            interactionMapper.adjustLikeCount(artworkId, -1);
        }
        return ApiResponse.ok();
    }

    @PostMapping("/artworks/{artworkId}/bookmark")
    @RequireFeature(configKey = "feature.social.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Transactional
    public ApiResponse<Void> bookmark(@PathVariable Long artworkId, @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork a = artworkMapper.selectById(artworkId);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        abac.assertCanViewArtwork(principal.userId(), principal.role(), a.getAuthorUserId(), a.getVisibility(),
                a.getModerationStatus(), a.getPublishStatus());
        if (interactionMapper.insertBookmark(principal.userId(), artworkId) > 0) {
            interactionMapper.adjustBookmarkCount(artworkId, 1);
        }
        return ApiResponse.ok();
    }

    @DeleteMapping("/artworks/{artworkId}/bookmark")
    @Transactional
    public ApiResponse<Void> unbookmark(@PathVariable Long artworkId, @AuthenticationPrincipal AuthPrincipal principal) {
        if (interactionMapper.deleteBookmark(principal.userId(), artworkId) > 0) {
            interactionMapper.adjustBookmarkCount(artworkId, -1);
        }
        return ApiResponse.ok();
    }

    @GetMapping("/bookmarks")
    @Operation(summary = "List current user's bookmarked artworks")
    public ApiResponse<List<Artwork>> listBookmarks(@RequestParam(defaultValue = "50") int limit,
                                                    @AuthenticationPrincipal AuthPrincipal principal) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        List<Long> ids = interactionMapper.findBookmarkedArtworkIds(principal.userId(), safeLimit);
        if (ids.isEmpty()) {
            return ApiResponse.ok(List.of());
        }
        List<Artwork> items = artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .in(Artwork::getId, ids)
                .isNull(Artwork::getDeletedAt));
        return ApiResponse.ok(items.stream()
                .filter(a -> abac.canViewArtwork(principal.userId(), principal.role(), a.getAuthorUserId(),
                        a.getVisibility(), a.getModerationStatus(), a.getPublishStatus()))
                .toList());
    }

    @PostMapping("/artworks/{artworkId}/comments")
    @RequireFeature(configKey = "feature.comment.enabled", penaltyFeature = "COMMENT", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Transactional
    @Operation(summary = "Post a comment on an artwork")
    public ApiResponse<Comment> addComment(@PathVariable Long artworkId,
                                           @Valid @RequestBody CreateCommentRequest req,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork a = artworkMapper.selectById(artworkId);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (Boolean.TRUE.equals(a.getCommentsDisabled())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Comments are disabled for this artwork");
        }
        abac.assertCanViewArtwork(principal.userId(), principal.role(), a.getAuthorUserId(), a.getVisibility(),
                a.getModerationStatus(), a.getPublishStatus());
        abac.assertNotBlocked(principal.userId(), a.getAuthorUserId());
        String clean = safety.sanitizePlainText(req.content());
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(clean);
        if (check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
        String modMode = configService.getString("moderation.mode");
        String status = (check.decision() == ContentSafetyGateway.Decision.REVIEW || "REVIEW_THEN_POST".equals(modMode))
                ? "PENDING" : "APPROVED";

        Comment parent = null;
        if (req.parentCommentId() != null) {
            parent = commentMapper.selectById(req.parentCommentId());
            if (parent == null || parent.getDeletedAt() != null || !artworkId.equals(parent.getArtworkId())
                    || !"APPROVED".equals(parent.getModerationStatus())) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Parent comment does not belong to this artwork or is not visible");
            }
        }
        Comment c = new Comment();
        c.setArtworkId(artworkId);
        c.setAuthorUserId(principal.userId());
        c.setParentCommentId(req.parentCommentId());
        c.setContent(clean);
        c.setModerationStatus(status);
        c.setCreatedAt(OffsetDateTime.now());
        commentMapper.insert(c);

        if ("PENDING".equals(status)) {
            ModerationTask task = new ModerationTask();
            task.setTargetType("COMMENT");
            task.setTargetId(c.getId());
            task.setStatus("PENDING");
            task.setReason(check.reason() == null || check.reason().isBlank() ? "Pre-publish review" : check.reason());
            task.setCreatedAt(OffsetDateTime.now());
            taskMapper.insert(task);
        } else {
            interactionMapper.adjustCommentCount(artworkId, 1);
            notificationService.notifyUser(a.getAuthorUserId(), principal.userId(), "COMMENT",
                    "ARTWORK", artworkId, Map.of("commentId", c.getId()));
            Long parentAuthorId = parent == null ? null : parent.getAuthorUserId();
            if (parent != null && parentAuthorId != null
                    && !principal.userId().equals(parentAuthorId)
                    && !parentAuthorId.equals(a.getAuthorUserId())) {
                notificationService.notifyUser(parentAuthorId, principal.userId(), "COMMENT_REPLY",
                        "ARTWORK", artworkId, Map.of("commentId", c.getId(), "parentCommentId", parent.getId()));
            }
            if (userMapper != null) {
                java.util.Set<String> mentions = CommunityInteractionService.extractMentionedUsernames(clean);
                int count = 0;
                for (String uname : mentions) {
                    if (count >= 10) break;
                    User mentioned = userMapper.findByUsernameActive(uname);
                    if (mentioned == null) continue;
                    Long mid = mentioned.getId();
                    if (mid.equals(principal.userId()) || mid.equals(a.getAuthorUserId()) || mid.equals(parentAuthorId)) {
                        continue;
                    }
                    notificationService.notifyUser(mid, principal.userId(), "MENTION",
                            "ARTWORK", artworkId, Map.of("commentId", c.getId()));
                    count++;
                }
            }
        }
        return ApiResponse.ok(c);
    }

    @DeleteMapping("/comments/{commentId}")
    @Transactional
    public ApiResponse<Void> deleteComment(@PathVariable Long commentId, @AuthenticationPrincipal AuthPrincipal principal) {
        Comment c = commentMapper.selectById(commentId);
        if (c == null || c.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Comment not found");
        }
        if (!c.getAuthorUserId().equals(principal.userId()) && !"ADMIN".equals(principal.role()) && !"MODERATOR".equals(principal.role())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to delete comment");
        }
        c.setDeletedAt(OffsetDateTime.now());
        commentMapper.updateById(c);
        if ("APPROVED".equals(c.getModerationStatus())) {
            interactionMapper.adjustCommentCount(c.getArtworkId(), -1);
        }
        return ApiResponse.ok();
    }

    @PostMapping("/comments/{commentId}/like")
    @Transactional
    @Operation(summary = "Like a comment (updates like_count for HOT sorting)")
    public ApiResponse<Void> likeComment(@PathVariable Long commentId, @AuthenticationPrincipal AuthPrincipal principal) {
        if (commentLikeMapper == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Comment likes unavailable");
        }
        Comment c = commentMapper.selectById(commentId);
        if (c == null || c.getDeletedAt() != null || !"APPROVED".equals(c.getModerationStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Comment not found");
        }
        if (commentLikeMapper.like(commentId, principal.userId()) == 1) {
            commentLikeMapper.adjustLikeCount(commentId, 1);
            notificationService.notifyUser(c.getAuthorUserId(), principal.userId(), "LIKE",
                    "COMMENT", commentId, Map.of("artworkId", c.getArtworkId()));
        }
        return ApiResponse.ok();
    }

    @DeleteMapping("/comments/{commentId}/like")
    @Transactional
    @Operation(summary = "Unlike a comment")
    public ApiResponse<Void> unlikeComment(@PathVariable Long commentId, @AuthenticationPrincipal AuthPrincipal principal) {
        if (commentLikeMapper == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Comment likes unavailable");
        }
        if (commentLikeMapper.unlike(commentId, principal.userId()) == 1) {
            commentLikeMapper.adjustLikeCount(commentId, -1);
        }
        return ApiResponse.ok();
    }

    public ApiResponse<List<Comment>> listComments(Long artworkId, int limit, AuthPrincipal principal) {
        return listComments(artworkId, null, "LATEST", null, limit, principal);
    }

    @GetMapping("/artworks/{artworkId}/comments")
    public ApiResponse<List<Comment>> listComments(@PathVariable Long artworkId,
                                                   @RequestParam(required = false) Long parentId,
                                                   @RequestParam(defaultValue = "LATEST") String sort,
                                                   @RequestParam(required = false) Long cursor,
                                                   @RequestParam(defaultValue = "50") int limit,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork a = artworkMapper.selectById(artworkId);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        abac.assertCanViewArtwork(principal.userId(), principal.role(), a.getAuthorUserId(), a.getVisibility(),
                a.getModerationStatus(), a.getPublishStatus());
        int safeLimit = Math.max(1, Math.min(100, limit));
        LambdaQueryWrapper<Comment> q = new LambdaQueryWrapper<Comment>()
                .eq(Comment::getArtworkId, artworkId)
                .eq(Comment::getModerationStatus, "APPROVED")
                .isNull(Comment::getDeletedAt);
        if (parentId != null) {
            q.eq(Comment::getParentCommentId, parentId);
        }
        if (cursor != null) {
            q.lt("HOT".equalsIgnoreCase(sort), Comment::getId, cursor)
             .gt(!"HOT".equalsIgnoreCase(sort), Comment::getId, cursor);
        }
        if ("HOT".equalsIgnoreCase(sort)) {
            q.orderByDesc(Comment::getLikeCount).orderByDesc(Comment::getId);
        } else {
            q.orderByAsc(Comment::getCreatedAt);
        }
        return ApiResponse.ok(commentMapper.selectList(q.last("LIMIT " + safeLimit)));
    }

    public record CreateCommentRequest(@NotBlank @Size(max = 1000) String content, Long parentCommentId) {}
}
