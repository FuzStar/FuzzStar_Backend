package com.fuzstar.backend.social.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.dm.service.DirectMessageService;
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
import com.fuzstar.backend.social.mapper.ArtworkInteractionMapper;
import com.fuzstar.backend.social.mapper.CommentLikeMapper;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import com.fuzstar.backend.social.model.Comment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class SocialService {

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
    private ApplicationEventPublisher applicationEventPublisher;

    public SocialService(UserFollowMapper followMapper,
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

    public void follow(Long actorId, Long targetUserId) {
        if (actorId.equals(targetUserId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Cannot follow yourself");
        }
        abac.assertNotBlocked(actorId, targetUserId);
        if (followMapper.follow(actorId, targetUserId) > 0) {
            notificationService.notifyUser(targetUserId, actorId, "FOLLOW", "USER", actorId, Map.of());
            if (applicationEventPublisher != null) {
                applicationEventPublisher.publishEvent(
                        new DirectMessageService.DmFollowBackEvent(actorId, targetUserId));
            }
        }
    }

    public void unfollow(Long actorId, Long targetUserId) {
        followMapper.unfollow(actorId, targetUserId);
    }

    @Transactional
    public void like(Long artworkId, Long actorId, String actorRole) {
        Artwork a = requireArtwork(artworkId);
        abac.assertCanViewArtwork(actorId, actorRole, a.getAuthorUserId(), a.getVisibility(),
                a.getModerationStatus(), a.getPublishStatus());
        if (interactionMapper.insertLike(actorId, artworkId) > 0) {
            interactionMapper.adjustLikeCount(artworkId, 1);
            notificationService.notifyUser(a.getAuthorUserId(), actorId, "LIKE", "ARTWORK", artworkId, Map.of());
        }
    }

    @Transactional
    public void unlike(Long artworkId, Long actorId) {
        if (interactionMapper.deleteLike(actorId, artworkId) > 0) {
            interactionMapper.adjustLikeCount(artworkId, -1);
        }
    }

    @Transactional
    public void bookmark(Long artworkId, Long actorId, String actorRole) {
        Artwork a = requireArtwork(artworkId);
        abac.assertCanViewArtwork(actorId, actorRole, a.getAuthorUserId(), a.getVisibility(),
                a.getModerationStatus(), a.getPublishStatus());
        if (interactionMapper.insertBookmark(actorId, artworkId) > 0) {
            interactionMapper.adjustBookmarkCount(artworkId, 1);
        }
    }

    @Transactional
    public void unbookmark(Long artworkId, Long actorId) {
        if (interactionMapper.deleteBookmark(actorId, artworkId) > 0) {
            interactionMapper.adjustBookmarkCount(artworkId, -1);
        }
    }

    public List<Artwork> listBookmarks(Long actorId, String actorRole, int limit) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        List<Long> ids = interactionMapper.findBookmarkedArtworkIds(actorId, safeLimit);
        if (ids.isEmpty()) {
            return List.of();
        }
        List<Artwork> items = artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .in(Artwork::getId, ids)
                .isNull(Artwork::getDeletedAt));
        return items.stream()
                .filter(a -> abac.canViewArtwork(actorId, actorRole, a.getAuthorUserId(),
                        a.getVisibility(), a.getModerationStatus(), a.getPublishStatus()))
                .toList();
    }

    @Transactional
    public Comment addComment(Long artworkId, Long actorId, String actorRole,
                              String content, Long parentCommentId) {
        Artwork a = requireArtwork(artworkId);
        if (Boolean.TRUE.equals(a.getCommentsDisabled())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Comments are disabled for this artwork");
        }
        abac.assertCanViewArtwork(actorId, actorRole, a.getAuthorUserId(), a.getVisibility(),
                a.getModerationStatus(), a.getPublishStatus());
        abac.assertNotBlocked(actorId, a.getAuthorUserId());
        String clean = safety.sanitizePlainText(content);
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(clean);
        if (check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
        String modMode = configService.getString("moderation.mode");
        String status = (check.decision() == ContentSafetyGateway.Decision.REVIEW || "REVIEW_THEN_POST".equals(modMode))
                ? "PENDING" : "APPROVED";

        Comment parent = null;
        if (parentCommentId != null) {
            parent = commentMapper.selectById(parentCommentId);
            if (parent == null || parent.getDeletedAt() != null || !artworkId.equals(parent.getArtworkId())
                    || !"APPROVED".equals(parent.getModerationStatus())) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "Parent comment does not belong to this artwork or is not visible");
            }
        }
        Comment c = new Comment();
        c.setArtworkId(artworkId);
        c.setAuthorUserId(actorId);
        c.setParentCommentId(parentCommentId);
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
            notificationService.notifyUser(a.getAuthorUserId(), actorId, "COMMENT",
                    "ARTWORK", artworkId, Map.of("commentId", c.getId()));
            Long parentAuthorId = parent == null ? null : parent.getAuthorUserId();
            if (parent != null && parentAuthorId != null
                    && !actorId.equals(parentAuthorId)
                    && !parentAuthorId.equals(a.getAuthorUserId())) {
                notificationService.notifyUser(parentAuthorId, actorId, "COMMENT_REPLY",
                        "ARTWORK", artworkId, Map.of("commentId", c.getId(), "parentCommentId", parent.getId()));
            }
            if (userMapper != null) {
                Set<String> mentions = CommunityInteractionService.extractMentionedUsernames(clean);
                int count = 0;
                for (String uname : mentions) {
                    if (count >= 10) break;
                    User mentioned = userMapper.findByUsernameActive(uname);
                    if (mentioned == null) continue;
                    Long mid = mentioned.getId();
                    if (mid.equals(actorId) || mid.equals(a.getAuthorUserId()) || mid.equals(parentAuthorId)) {
                        continue;
                    }
                    notificationService.notifyUser(mid, actorId, "MENTION",
                            "ARTWORK", artworkId, Map.of("commentId", c.getId()));
                    count++;
                }
            }
        }
        return c;
    }

    @Transactional
    public void deleteComment(Long commentId, Long actorId, String actorRole) {
        Comment c = commentMapper.selectById(commentId);
        if (c == null || c.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Comment not found");
        }
        if (!c.getAuthorUserId().equals(actorId) && !"ADMIN".equals(actorRole) && !"MODERATOR".equals(actorRole)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to delete comment");
        }
        c.setDeletedAt(OffsetDateTime.now());
        commentMapper.updateById(c);
        if ("APPROVED".equals(c.getModerationStatus())) {
            interactionMapper.adjustCommentCount(c.getArtworkId(), -1);
        }
    }

    @Transactional
    public void likeComment(Long commentId, Long actorId) {
        if (commentLikeMapper == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Comment likes unavailable");
        }
        Comment c = commentMapper.selectById(commentId);
        if (c == null || c.getDeletedAt() != null || !"APPROVED".equals(c.getModerationStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Comment not found");
        }
        if (commentLikeMapper.like(commentId, actorId) == 1) {
            commentLikeMapper.adjustLikeCount(commentId, 1);
            notificationService.notifyUser(c.getAuthorUserId(), actorId, "LIKE",
                    "COMMENT", commentId, Map.of("artworkId", c.getArtworkId()));
        }
    }

    @Transactional
    public void unlikeComment(Long commentId, Long actorId) {
        if (commentLikeMapper == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Comment likes unavailable");
        }
        if (commentLikeMapper.unlike(commentId, actorId) == 1) {
            commentLikeMapper.adjustLikeCount(commentId, -1);
        }
    }

    public List<Comment> listComments(Long artworkId, Long parentId, String sort, Long cursor,
                                      int limit, Long actorId, String actorRole) {
        Artwork a = requireArtwork(artworkId);
        abac.assertCanViewArtwork(actorId, actorRole, a.getAuthorUserId(), a.getVisibility(),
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
        return commentMapper.selectList(q.last("LIMIT " + safeLimit));
    }

    private Artwork requireArtwork(Long artworkId) {
        Artwork a = artworkMapper.selectById(artworkId);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        return a;
    }
}
