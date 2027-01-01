package com.fuzstar.backend.forum.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.forum.mapper.ForumBoardMapper;
import com.fuzstar.backend.forum.enhanced.service.ForumEnhancedService;
import com.fuzstar.backend.forum.mapper.ForumPostLikeMapper;
import com.fuzstar.backend.forum.mapper.ForumPostMapper;
import com.fuzstar.backend.forum.mapper.ForumPostReactionMapper;
import com.fuzstar.backend.forum.mapper.ForumPostRevisionMapper;
import com.fuzstar.backend.forum.mapper.ForumTopicMapper;
import com.fuzstar.backend.forum.mapper.ForumTopicSubscriptionMapper;
import com.fuzstar.backend.forum.model.ForumBoard;
import com.fuzstar.backend.forum.model.ForumPost;
import com.fuzstar.backend.forum.model.ForumPostReaction;
import com.fuzstar.backend.forum.model.ForumPostRevision;
import com.fuzstar.backend.forum.model.ForumTopic;
import com.fuzstar.backend.forum.model.ForumTopicSubscription;
import com.fuzstar.backend.growth.service.GrowthAndPointsService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.ops.metrics.FuzzStarMetrics;
import com.fuzstar.backend.penalty.PenaltyGuardService;
import com.fuzstar.backend.social.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ForumPostService {

    private final ForumPostMapper postMapper;
    private final ForumPostRevisionMapper revisionMapper;
    private final ForumPostLikeMapper likeMapper;
    private final ForumPostReactionMapper reactionMapper;
    private final ForumTopicMapper topicMapper;
    private final ForumBoardMapper boardMapper;
    private final ForumTopicSubscriptionMapper topicSubMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ForumEnhancedService forumEnhancedService;
    private final ForumTopicService topicService;
    private final ForumBoardService boardService;
    private final ForumTrustLevelService trustLevelService;
    private final DynamicConfigService configService;
    private final PenaltyGuardService penaltyGuard;
    private final StringRedisTemplate redis;
    @Autowired(required = false)
    private GrowthAndPointsService growthService;
    @Autowired(required = false)
    private NotificationService notificationService;
    private final AuditLogService auditLogService;
    @Autowired(required = false)
    private FuzzStarMetrics metrics;

    public ForumPostService(ForumPostMapper postMapper,
                            ForumPostRevisionMapper revisionMapper,
                            ForumPostLikeMapper likeMapper,
                            ForumPostReactionMapper reactionMapper,
                            ForumTopicMapper topicMapper,
                            ForumBoardMapper boardMapper,
                            ForumTopicSubscriptionMapper topicSubMapper,
                            ForumTopicService topicService,
                            ForumBoardService boardService,
                            ForumTrustLevelService trustLevelService,
                            DynamicConfigService configService,
                            PenaltyGuardService penaltyGuard,
                            StringRedisTemplate redis,
                            AuditLogService auditLogService) {
        this.postMapper = postMapper;
        this.revisionMapper = revisionMapper;
        this.likeMapper = likeMapper;
        this.reactionMapper = reactionMapper;
        this.topicMapper = topicMapper;
        this.boardMapper = boardMapper;
        this.topicSubMapper = topicSubMapper;
        this.topicService = topicService;
        this.boardService = boardService;
        this.trustLevelService = trustLevelService;
        this.configService = configService;
        this.penaltyGuard = penaltyGuard;
        this.redis = redis;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public Map<String, Object> createPost(Long topicId, Long userId, String userRole,
                                          String contentMd, Integer replyToPostNumber, boolean anonymous) {
        return createPost(topicId, userId, userRole, contentMd,
                ForumRichTextSanitizer.FORMAT_MARKDOWN, replyToPostNumber, anonymous);
    }

    @Transactional
    public Map<String, Object> createPost(Long topicId, Long userId, String userRole,
                                          String contentMd, String contentFormat,
                                          Integer replyToPostNumber, boolean anonymous) {
        boardService.assertForumEnabled();
        penaltyGuard.assertNotMuted(userId);
        ForumTopic topic = topicService.requireVisibleTopic(topicId, userId, userRole);
        if (Boolean.TRUE.equals(topic.getIsLocked())
                && !boardService.canModerateBoard(userId, userRole, topic.getBoardId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "This topic is locked");
        }
        ForumBoard board = boardService.requireBoard(topic.getBoardId());
        if (anonymous && !Boolean.TRUE.equals(board.getAllowAnonymous())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Anonymous posting is disabled in this board");
        }
        int slowSeconds = topic.getSlowModeSeconds() == null ? 0 : topic.getSlowModeSeconds();
        if (slowSeconds > 0 && !boardService.canModerateBoard(userId, userRole, topic.getBoardId())) {
            String slowKey = "fs:forum:slow:" + topicId + ":" + userId;
            Boolean acquired = redis.opsForValue().setIfAbsent(slowKey, "1", Duration.ofSeconds(slowSeconds));
            if (Boolean.FALSE.equals(acquired)) {
                if (metrics != null) metrics.incrementForumSlowModeRejected();
                throw new BusinessException(ErrorCode.RATE_LIMITED,
                        "Slow mode is active: please wait before replying again");
            }
        }
        int maxContent = configService.getInt("forum.post.content_max_length");
        ForumRichTextSanitizer.SanitizedContent sanitized = topicService.sanitizePostContent(userId, contentMd, contentFormat, maxContent);

        String quoteExcerpt = "";
        ForumPost quoted = null;
        if (replyToPostNumber != null && replyToPostNumber > 0) {
            quoted = postMapper.selectOne(new LambdaQueryWrapper<ForumPost>()
                    .eq(ForumPost::getTopicId, topicId)
                    .eq(ForumPost::getPostNumber, replyToPostNumber)
                    .isNull(ForumPost::getDeletedAt));
            if (quoted != null) {
                quoteExcerpt = ForumRichTextSanitizer.extractQuoteExcerpt(
                        quoted.getContentFormat(), quoted.getContentMd(), 140);
            }
        }

        // Serialize floor-number allocation per topic row to eliminate concurrent duplicate post_number races
        ForumTopic lockedTopic = topicMapper.selectByIdForUpdate(topicId);
        if (lockedTopic != null) {
            topic = lockedTopic;
        }
        int nextPostNum = (topic.getLastPostNumber() == null ? 1 : topic.getLastPostNumber()) + 1;
        OffsetDateTime now = OffsetDateTime.now();
        String alias = anonymous ? topicService.buildAnonymousAlias(userId) : "";

        ForumPost post = new ForumPost();
        post.setTopicId(topicId);
        post.setPostNumber(nextPostNum);
        post.setAuthorUserId(userId);
        post.setIsAnonymous(anonymous);
        post.setAnonymousAlias(alias);
        post.setContentFormat(sanitized.format());
        post.setContentMd(sanitized.rawStored());
        post.setContentHtml(sanitized.safeHtml());
        post.setReplyToPostNumber(replyToPostNumber);
        post.setQuoteExcerpt(quoteExcerpt);
        post.setLikeCount(0);
        post.setIsWikiEditable(Boolean.TRUE.equals(topic.getIsWiki()));
        post.setModerationStatus("APPROVED");
        post.setEditCount(0);
        post.setCreatedAt(now);
        post.setUpdatedAt(now);
        postMapper.insert(post);

        UpdateWrapper<ForumTopic> tuw = new UpdateWrapper<ForumTopic>()
                .eq("id", topicId)
                .setSql("reply_count = reply_count + 1")
                .set("last_post_number", nextPostNum)
                .set("last_replied_by", userId)
                .set("updated_at", now);
        if (!Boolean.TRUE.equals(topic.getIsSunk())) {
            tuw.set("last_replied_at", now);
        }
        topicMapper.update(null, tuw);
        boardMapper.update(null, new UpdateWrapper<ForumBoard>()
                .eq("id", topic.getBoardId())
                .setSql("post_count = post_count + 1")
                .set("updated_at", now));
        trustLevelService.recordActivity(userId, 0, 0, 1, 0);
        if (metrics != null) metrics.incrementForumPostsCreated();

        if (growthService != null) {
            long xp = Math.max(0L, configService.getLong("forum.reward.post_created_xp"));
            long pts = Math.max(0L, configService.getLong("forum.reward.post_created_points"));
            growthService.awardAction(userId, "FORUM_POST_CREATED", xp, pts,
                    "FORUM_POST", String.valueOf(post.getId()), topic.getTitle());
        }
        if (notificationService != null) {
            Long actor = anonymous ? null : userId;
            if (!Objects.equals(topic.getAuthorUserId(), userId)) {
                notificationService.notifyUser(topic.getAuthorUserId(), actor, "FORUM_REPLY",
                        "FORUM_TOPIC", topicId, Map.of("postNumber", nextPostNum, "title", topic.getTitle()));
            }
            if (quoted != null && !Objects.equals(quoted.getAuthorUserId(), userId)
                    && !Objects.equals(quoted.getAuthorUserId(), topic.getAuthorUserId())) {
                notificationService.notifyUser(quoted.getAuthorUserId(), actor, "FORUM_QUOTE",
                        "FORUM_TOPIC", topicId, Map.of("postNumber", nextPostNum, "title", topic.getTitle()));
            }
            List<ForumTopicSubscription> watchers = topicSubMapper.selectList(new LambdaQueryWrapper<ForumTopicSubscription>()
                    .eq(ForumTopicSubscription::getTopicId, topicId)
                    .eq(ForumTopicSubscription::getLevel, "WATCHING")
                    .last("LIMIT 200"));
            for (ForumTopicSubscription sub : watchers) {
                if (!Objects.equals(sub.getUserId(), userId)
                        && !Objects.equals(sub.getUserId(), topic.getAuthorUserId())) {
                    notificationService.notifyUser(sub.getUserId(), actor, "FORUM_TOPIC_UPDATE",
                            "FORUM_TOPIC", topicId, Map.of("postNumber", nextPostNum, "title", topic.getTitle()));
                }
            }
        }
        return ForumTopicService.maskPost(post);
    }

    public List<Map<String, Object>> listPosts(Long topicId, boolean onlyAuthor, int fromPostNumber,
                                               int limit, Long viewerId, String viewerRole) {
        ForumTopic topic = topicService.requireVisibleTopic(topicId, viewerId, viewerRole);
        int safeLimit = Math.min(100, Math.max(1, limit));
        LambdaQueryWrapper<ForumPost> q = new LambdaQueryWrapper<ForumPost>()
                .eq(ForumPost::getTopicId, topicId)
                .ge(ForumPost::getPostNumber, Math.max(1, fromPostNumber))
                .orderByAsc(ForumPost::getPostNumber)
                .last("LIMIT " + safeLimit);
        if (onlyAuthor) {
            q.eq(ForumPost::getAuthorUserId, topic.getAuthorUserId());
        }
        List<ForumPost> posts = postMapper.selectList(q);
        if (posts.isEmpty()) {
            return List.of();
        }
        List<Long> ids = posts.stream().map(ForumPost::getId).toList();
        List<ForumPostReaction> reactions = reactionMapper.selectList(new LambdaQueryWrapper<ForumPostReaction>()
                .in(ForumPostReaction::getPostId, ids));
        Map<Long, Map<String, Long>> reactionCounts = reactions.stream()
                .collect(Collectors.groupingBy(ForumPostReaction::getPostId,
                        Collectors.groupingBy(ForumPostReaction::getReactionCode, Collectors.counting())));
        return posts.stream().map(p -> {
            Map<String, Object> m = ForumTopicService.maskPost(p);
            m.put("reactions", reactionCounts.getOrDefault(p.getId(), Map.of()));
            return m;
        }).toList();
    }

    @Transactional
    public Map<String, Object> editPost(Long postId, Long editorId, String editorRole,
                                        String newContentMd, String editReason) {
        return editPost(postId, editorId, editorRole, newContentMd, null, editReason);
    }

    @Transactional
    public Map<String, Object> editPost(Long postId, Long editorId, String editorRole,
                                        String newContentMd, String contentFormat, String editReason) {
        ForumPost post = postMapper.selectById(postId);
        if (post == null || post.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum post not found");
        }
        ForumTopic topic = topicService.requireVisibleTopic(post.getTopicId(), editorId, editorRole);
        boolean isMod = boardService.canModerateBoard(editorId, editorRole, topic.getBoardId());
        if (forumEnhancedService != null && !isMod) {
            forumEnhancedService.assertNotLockedByOther(postId, editorId);
        }
        boolean isOwner = Objects.equals(post.getAuthorUserId(), editorId);
        boolean isWiki = Boolean.TRUE.equals(post.getIsWikiEditable());
        if (!isMod) {
            if (isWiki) {
                int minWikiTl = configService.getInt("forum.trust.wiki_edit_min_level");
                trustLevelService.assertTrustLevel(editorId, minWikiTl, "editing wiki posts");
            } else if (isOwner) {
                int windowMin = configService.getInt("forum.post.edit_window_minutes");
                if (post.getCreatedAt() != null
                        && post.getCreatedAt().plusMinutes(windowMin).isBefore(OffsetDateTime.now())) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Edit window has expired");
                }
            } else {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to edit this post");
            }
        }
        int maxContent = configService.getInt("forum.post.content_max_length");
        String effectiveFormat = (contentFormat == null || contentFormat.isBlank())
                ? post.getContentFormat() : contentFormat;
        ForumRichTextSanitizer.SanitizedContent sanitized =
                topicService.sanitizePostContent(editorId, newContentMd, effectiveFormat, maxContent);

        int nextRev = (post.getEditCount() == null ? 0 : post.getEditCount()) + 1;
        OffsetDateTime now = OffsetDateTime.now();
        ForumPostRevision rev = new ForumPostRevision();
        rev.setPostId(postId);
        rev.setRevisionNumber(nextRev);
        rev.setEditorUserId(editorId);
        rev.setPreviousContentMd(post.getContentMd());
        rev.setNewContentMd(sanitized.rawStored());
        rev.setEditReason(editReason == null ? "" : editReason.trim());
        rev.setCreatedAt(now);
        revisionMapper.insert(rev);

        post.setContentFormat(sanitized.format());
        post.setContentMd(sanitized.rawStored());
        post.setContentHtml(sanitized.safeHtml());
        post.setEditCount(nextRev);
        post.setLastEditedBy(editorId);
        post.setLastEditedAt(now);
        post.setUpdatedAt(now);
        postMapper.updateById(post);
        if (forumEnhancedService != null) {
            forumEnhancedService.recordRevision(postId, editorId, topic.getTitle(), sanitized.safeHtml(), editReason);
            forumEnhancedService.releaseEditLock(postId, editorId, true);
        }
        return ForumTopicService.maskPost(post);
    }

    public List<ForumPostRevision> listRevisions(Long postId) {
        ForumPost post = postMapper.selectById(postId);
        if (post == null || post.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum post not found");
        }
        return revisionMapper.selectList(new LambdaQueryWrapper<ForumPostRevision>()
                .eq(ForumPostRevision::getPostId, postId)
                .orderByDesc(ForumPostRevision::getRevisionNumber));
    }

    @Transactional
    public void deletePost(Long postId, Long actorId, String actorRole) {
        ForumPost post = postMapper.selectById(postId);
        if (post == null || post.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum post not found");
        }
        ForumTopic topic = topicService.requireVisibleTopic(post.getTopicId(), actorId, actorRole);
        boolean allowed = Objects.equals(post.getAuthorUserId(), actorId)
                || boardService.canModerateBoard(actorId, actorRole, topic.getBoardId());
        if (!allowed) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to delete this post");
        }
        OffsetDateTime now = OffsetDateTime.now();
        post.setDeletedAt(now);
        post.setUpdatedAt(now);
        postMapper.updateById(post);
        if (post.getPostNumber() != null && post.getPostNumber() > 1) {
            topicMapper.update(null, new UpdateWrapper<ForumTopic>()
                    .eq("id", topic.getId())
                    .setSql("reply_count = GREATEST(0, reply_count - 1)")
                    .set("updated_at", now));
        }
        boardMapper.update(null, new UpdateWrapper<ForumBoard>()
                .eq("id", topic.getBoardId())
                .setSql("post_count = GREATEST(0, post_count - 1)")
                .set("updated_at", now));
        if (auditLogService != null) {
            auditLogService.record(actorId, "FORUM_POST_DELETED", "FORUM_POST", postId,
                    Map.of("topicId", topic.getId(), "postNumber", post.getPostNumber()), null);
        }
    }

    @Transactional
    public void likePost(Long postId, Long userId) {
        ForumPost post = postMapper.selectById(postId);
        if (post == null || post.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum post not found");
        }
        if (likeMapper.like(postId, userId) == 1) {
            postMapper.update(null, new UpdateWrapper<ForumPost>()
                    .eq("id", postId).setSql("like_count = like_count + 1"));
            topicMapper.update(null, new UpdateWrapper<ForumTopic>()
                    .eq("id", post.getTopicId()).setSql("like_count = like_count + 1"));
            trustLevelService.recordActivity(post.getAuthorUserId(), 0, 0, 0, 1);
        }
    }

    @Transactional
    public void unlikePost(Long postId, Long userId) {
        if (likeMapper.unlike(postId, userId) == 1) {
            postMapper.update(null, new UpdateWrapper<ForumPost>()
                    .eq("id", postId).setSql("like_count = GREATEST(0, like_count - 1)"));
        }
    }

    @Transactional
    public void addReaction(Long postId, Long userId, String reactionCode) {
        ForumPost post = postMapper.selectById(postId);
        if (post == null || post.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum post not found");
        }
        String code = reactionCode == null ? "" : reactionCode.trim().toUpperCase(Locale.ROOT);
        Set<String> allowed = Set.copyOf(configService.getCsvList("forum.reactions.allowed_codes").stream()
                .map(s -> s.trim().toUpperCase(Locale.ROOT)).toList());
        if (!allowed.contains(code)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported reaction code: " + code);
        }
        reactionMapper.addReaction(postId, userId, code);
    }

    @Transactional
    public void removeReaction(Long postId, Long userId, String reactionCode) {
        String code = reactionCode == null ? "" : reactionCode.trim().toUpperCase(Locale.ROOT);
        reactionMapper.removeReaction(postId, userId, code);
    }
}
