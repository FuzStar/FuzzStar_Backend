package com.fuzstar.backend.forum.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.forum.mapper.ForumBoardMapper;
import com.fuzstar.backend.forum.mapper.ForumPostMapper;
import com.fuzstar.backend.forum.mapper.ForumTopicMapper;
import com.fuzstar.backend.forum.model.ForumBoard;
import com.fuzstar.backend.forum.model.ForumPost;
import com.fuzstar.backend.forum.model.ForumTopic;
import com.fuzstar.backend.moderation.service.AuditLogService;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Package-private moderation operations (move/merge/split) extracted from {@link ForumTopicService}
 * to keep topic lifecycle and heavy structural mutations cleanly separated.
 */
final class ForumTopicModerationOps {

    private ForumTopicModerationOps() {}

    static ForumTopic moveTopic(ForumTopic topic, Long targetBoardId, Long operatorId, String operatorRole,
                                ForumBoardService boardService, ForumTopicMapper topicMapper,
                                ForumBoardMapper boardMapper, AuditLogService auditLogService) {
        boardService.assertCanModerateBoard(operatorId, operatorRole, topic.getBoardId());
        boardService.requireBoard(targetBoardId);
        Long oldBoardId = topic.getBoardId();
        int movedPosts = (topic.getReplyCount() == null ? 0 : topic.getReplyCount()) + 1;
        OffsetDateTime now = OffsetDateTime.now();
        topic.setBoardId(targetBoardId);
        topic.setUpdatedAt(now);
        topicMapper.updateById(topic);
        if (!Objects.equals(oldBoardId, targetBoardId)) {
            boardMapper.update(null, new UpdateWrapper<ForumBoard>()
                    .eq("id", oldBoardId)
                    .setSql("topic_count = GREATEST(0, topic_count - 1), post_count = GREATEST(0, post_count - " + movedPosts + ")")
                    .set("updated_at", now));
            boardMapper.update(null, new UpdateWrapper<ForumBoard>()
                    .eq("id", targetBoardId)
                    .setSql("topic_count = topic_count + 1, post_count = post_count + " + movedPosts)
                    .set("updated_at", now));
        }
        auditLogService.record(operatorId, "FORUM_TOPIC_MOVED", "FORUM_TOPIC", topic.getId(),
                Map.of("fromBoardId", oldBoardId, "toBoardId", targetBoardId), null);
        return topic;
    }

    static Map<String, Object> mergeTopics(Long sourceTopicId, Long targetTopicId, Long operatorId, String operatorRole,
                                           ForumTopicService topicService, ForumBoardService boardService,
                                           ForumTopicMapper topicMapper, ForumPostMapper postMapper,
                                           ForumBoardMapper boardMapper, AuditLogService auditLogService) {
        if (Objects.equals(sourceTopicId, targetTopicId)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Cannot merge a topic into itself");
        }
        Long firstId = sourceTopicId < targetTopicId ? sourceTopicId : targetTopicId;
        Long secondId = sourceTopicId < targetTopicId ? targetTopicId : sourceTopicId;
        ForumTopic lockedFirst = topicMapper.selectByIdForUpdate(firstId);
        ForumTopic lockedSecond = topicMapper.selectByIdForUpdate(secondId);
        ForumTopic source = topicService.requireVisibleTopic(sourceTopicId, operatorId, operatorRole);
        ForumTopic target = topicService.requireVisibleTopic(targetTopicId, operatorId, operatorRole);
        if (lockedFirst != null) {
            if (Objects.equals(firstId, sourceTopicId)) source = lockedFirst;
            else target = lockedFirst;
        }
        if (lockedSecond != null) {
            if (Objects.equals(secondId, sourceTopicId)) source = lockedSecond;
            else target = lockedSecond;
        }
        boardService.assertCanModerateBoard(operatorId, operatorRole, source.getBoardId());
        boardService.assertCanModerateBoard(operatorId, operatorRole, target.getBoardId());

        List<ForumPost> moving = postMapper.selectList(new LambdaQueryWrapper<ForumPost>()
                .eq(ForumPost::getTopicId, sourceTopicId)
                .isNull(ForumPost::getDeletedAt)
                .orderByAsc(ForumPost::getPostNumber));
        int nextNum = (target.getLastPostNumber() == null ? 1 : target.getLastPostNumber()) + 1;
        OffsetDateTime now = OffsetDateTime.now();
        for (ForumPost p : moving) {
            p.setTopicId(targetTopicId);
            p.setPostNumber(nextNum++);
            p.setUpdatedAt(now);
            postMapper.updateById(p);
        }
        target.setLastPostNumber(nextNum - 1);
        target.setReplyCount((target.getReplyCount() == null ? 0 : target.getReplyCount()) + moving.size());
        target.setLastRepliedAt(now);
        target.setUpdatedAt(now);
        topicMapper.updateById(target);

        source.setIsLocked(true);
        source.setIsSunk(true);
        source.setUpdatedAt(now);
        topicMapper.updateById(source);

        if (!Objects.equals(source.getBoardId(), target.getBoardId()) && !moving.isEmpty()) {
            boardMapper.update(null, new UpdateWrapper<ForumBoard>()
                    .eq("id", source.getBoardId())
                    .setSql("post_count = GREATEST(0, post_count - " + moving.size() + ")")
                    .set("updated_at", now));
            boardMapper.update(null, new UpdateWrapper<ForumBoard>()
                    .eq("id", target.getBoardId())
                    .setSql("post_count = post_count + " + moving.size())
                    .set("updated_at", now));
        }

        auditLogService.record(operatorId, "FORUM_TOPIC_MERGED", "FORUM_TOPIC", targetTopicId,
                Map.of("sourceTopicId", sourceTopicId, "movedPosts", moving.size()), null);
        return Map.of("sourceTopicId", sourceTopicId, "targetTopicId", targetTopicId, "movedPosts", moving.size());
    }

    static Map<String, Object> splitTopic(Long sourceTopicId, List<Long> postIds, Long targetBoardId,
                                          String newTitle, Long operatorId, String operatorRole,
                                          ForumTopicService topicService, ForumBoardService boardService,
                                          ForumTopicMapper topicMapper, ForumPostMapper postMapper,
                                          ForumBoardMapper boardMapper, DynamicConfigService configService,
                                          AuditLogService auditLogService) {
        if (postIds == null || postIds.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "postIds must not be empty");
        }
        ForumTopic lockedSource = topicMapper.selectByIdForUpdate(sourceTopicId);
        ForumTopic source = lockedSource != null ? lockedSource : topicService.requireVisibleTopic(sourceTopicId, operatorId, operatorRole);
        boardService.assertCanModerateBoard(operatorId, operatorRole, source.getBoardId());
        boardService.requireBoard(targetBoardId);
        int maxTitle = configService.getInt("forum.topic.title_max_length");
        String cleanTitle = topicService.cleanAndCheck(newTitle, maxTitle, "newTitle");

        List<ForumPost> selected = postMapper.selectList(new LambdaQueryWrapper<ForumPost>()
                .eq(ForumPost::getTopicId, sourceTopicId)
                .in(ForumPost::getId, postIds)
                .isNull(ForumPost::getDeletedAt)
                .orderByAsc(ForumPost::getPostNumber));
        if (selected.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "No matching posts found to split");
        }
        OffsetDateTime now = OffsetDateTime.now();
        ForumTopic newTopic = new ForumTopic();
        newTopic.setBoardId(targetBoardId);
        newTopic.setAuthorUserId(selected.get(0).getAuthorUserId());
        newTopic.setIsAnonymous(Boolean.TRUE.equals(selected.get(0).getIsAnonymous()));
        newTopic.setAnonymousAlias(selected.get(0).getAnonymousAlias() == null ? "" : selected.get(0).getAnonymousAlias());
        newTopic.setTitle(cleanTitle);
        newTopic.setPrefix("");
        newTopic.setTags(List.of());
        newTopic.setEmbeddedRefsJson("[]");
        newTopic.setIsPinned(false);
        newTopic.setPinScope("NONE");
        newTopic.setIsEssence(false);
        newTopic.setIsLocked(false);
        newTopic.setIsSunk(false);
        newTopic.setIsWiki(false);
        newTopic.setSlowModeSeconds(0);
        newTopic.setModerationStatus("APPROVED");
        newTopic.setViewCount(0L);
        newTopic.setReplyCount(Math.max(0, selected.size() - 1));
        newTopic.setLikeCount(0);
        newTopic.setLastPostNumber(selected.size());
        newTopic.setLastRepliedAt(now);
        newTopic.setLastRepliedBy(selected.get(selected.size() - 1).getAuthorUserId());
        newTopic.setCreatedAt(now);
        newTopic.setUpdatedAt(now);
        topicMapper.insert(newTopic);

        int num = 1;
        for (ForumPost p : selected) {
            p.setTopicId(newTopic.getId());
            p.setPostNumber(num++);
            p.setUpdatedAt(now);
            postMapper.updateById(p);
        }
        int movedCount = selected.size();
        topicMapper.update(null, new UpdateWrapper<ForumTopic>()
                .eq("id", sourceTopicId)
                .setSql("reply_count = GREATEST(0, reply_count - " + movedCount + ")")
                .set("updated_at", now));
        if (!Objects.equals(source.getBoardId(), targetBoardId)) {
            boardMapper.update(null, new UpdateWrapper<ForumBoard>()
                    .eq("id", source.getBoardId())
                    .setSql("post_count = GREATEST(0, post_count - " + movedCount + ")")
                    .set("updated_at", now));
            boardMapper.update(null, new UpdateWrapper<ForumBoard>()
                    .eq("id", targetBoardId)
                    .setSql("topic_count = topic_count + 1, post_count = post_count + " + movedCount)
                    .set("updated_at", now));
        } else {
            boardMapper.update(null, new UpdateWrapper<ForumBoard>()
                    .eq("id", targetBoardId)
                    .setSql("topic_count = topic_count + 1")
                    .set("updated_at", now));
        }
        auditLogService.record(operatorId, "FORUM_TOPIC_SPLIT", "FORUM_TOPIC", newTopic.getId(),
                Map.of("sourceTopicId", sourceTopicId, "movedPosts", movedCount), null);
        return Map.of("sourceTopicId", sourceTopicId, "newTopicId", newTopic.getId(), "movedPosts", movedCount);
    }
}
