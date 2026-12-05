package com.fuzzstar.backend.module.interact.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.InteractProperties;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.mapper.UserMapper;
import com.fuzzstar.backend.module.feed.entity.PostEntity;
import com.fuzzstar.backend.module.feed.mapper.PostMapper;
import com.fuzzstar.backend.module.forum.entity.ForumTopicEntity;
import com.fuzzstar.backend.module.forum.entity.TopicReplyEntity;
import com.fuzzstar.backend.module.forum.mapper.ForumTopicMapper;
import com.fuzzstar.backend.module.forum.mapper.TopicReplyMapper;
import com.fuzzstar.backend.module.interact.entity.CommentEntity;
import com.fuzzstar.backend.module.interact.entity.ReactionEntity;
import com.fuzzstar.backend.module.interact.mapper.CommentMapper;
import com.fuzzstar.backend.module.interact.mapper.ReactionMapper;
import com.fuzzstar.backend.module.notify.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 表情反应。每人每目标一条：重发同表情即取消，换表情即覆盖，与点赞并存。
 * 表情限定白名单，防组合字符滥用。
 */
@Service
public class ReactionService {

    public static final int TARGET_POST = 1;
    public static final int TARGET_COMMENT = 2;
    public static final int TARGET_TOPIC = 3;
    public static final int TARGET_TOPIC_REPLY = 4;

    private final ReactionMapper reactionMapper;
    private final PostMapper postMapper;
    private final CommentMapper commentMapper;
    private final ForumTopicMapper topicMapper;
    private final TopicReplyMapper replyMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;
    private final InteractProperties props;

    public ReactionService(ReactionMapper reactionMapper, PostMapper postMapper,
                           CommentMapper commentMapper, ForumTopicMapper topicMapper,
                           TopicReplyMapper replyMapper, UserMapper userMapper,
                           NotificationService notificationService, InteractProperties props) {
        this.reactionMapper = reactionMapper;
        this.postMapper = postMapper;
        this.commentMapper = commentMapper;
        this.topicMapper = topicMapper;
        this.replyMapper = replyMapper;
        this.userMapper = userMapper;
        this.notificationService = notificationService;
        this.props = props;
    }

    public record ReactionState(Map<String, Long> reactions, String mine) {
    }

    public ReactionState toggle(long userId, int targetType, long targetId, String emoji) {
        String name = requireAllowedEmoji(emoji);
        TargetRef target = requireLiveTarget(userId, targetType, targetId);

        ReactionEntity existing = reactionMapper.selectOne(new LambdaQueryWrapper<ReactionEntity>()
                .eq(ReactionEntity::getUserId, userId)
                .eq(ReactionEntity::getTargetType, targetType)
                .eq(ReactionEntity::getTargetId, targetId));
        String mine;
        if (existing == null) {
            ReactionEntity row = new ReactionEntity();
            row.setUserId(userId);
            row.setTargetType(targetType);
            row.setTargetId(targetId);
            row.setEmoji(name);
            row.setCreatedAt(LocalDateTime.now());
            reactionMapper.insert(row);
            mine = name;
            if (target.ownerId() != userId) {
                notificationService.create(target.ownerId(), NotificationService.TYPE_REACTION,
                        nicknameOf(userId) + " 对你的" + target.scene() + "发表了反应 " + name,
                        target.link());
            }
        } else if (existing.getEmoji().equals(name)) {
            reactionMapper.deleteById(new LambdaQueryWrapper<ReactionEntity>()
                    .eq(ReactionEntity::getUserId, userId)
                    .eq(ReactionEntity::getTargetType, targetType)
                    .eq(ReactionEntity::getTargetId, targetId));
            mine = null;
        } else {
            existing.setEmoji(name);
            reactionMapper.update(existing,
                    new LambdaQueryWrapper<ReactionEntity>()
                            .eq(ReactionEntity::getUserId, userId)
                            .eq(ReactionEntity::getTargetType, targetType)
                            .eq(ReactionEntity::getTargetId, targetId));
            mine = name;
        }
        return state(targetType, targetId, mine);
    }

    /** 按目标批量聚合表情计数，mine 为当前查看者自己的反应 */
    public Map<Long, ReactionState> batch(int targetType, List<Long> targetIds, Long viewerId) {
        if (targetIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Map<String, Long>> counts = new HashMap<>();
        for (ReactionEntity row : reactionMapper.selectList(new LambdaQueryWrapper<ReactionEntity>()
                .eq(ReactionEntity::getTargetType, targetType)
                .in(ReactionEntity::getTargetId, targetIds))) {
            counts.computeIfAbsent(row.getTargetId(), k -> new HashMap<>())
                    .merge(row.getEmoji(), 1L, Long::sum);
        }
        Map<Long, String> mine = new HashMap<>();
        if (viewerId != null) {
            for (ReactionEntity row : reactionMapper.selectList(new LambdaQueryWrapper<ReactionEntity>()
                    .eq(ReactionEntity::getUserId, viewerId)
                    .eq(ReactionEntity::getTargetType, targetType)
                    .in(ReactionEntity::getTargetId, targetIds))) {
                mine.put(row.getTargetId(), row.getEmoji());
            }
        }
        Map<Long, ReactionState> result = new LinkedHashMap<>();
        for (Long id : targetIds) {
            result.put(id, new ReactionState(
                    counts.getOrDefault(id, Map.of()), mine.get(id)));
        }
        return result;
    }

    /** 聚合计数；mine 由调用方传入（切换后自己的最新反应，可为 null） */
    public ReactionState state(int targetType, long targetId, String mine) {
        Map<Long, ReactionState> states = batch(targetType, List.of(targetId), null);
        ReactionState counted = states.getOrDefault(targetId,
                new ReactionState(Map.of(), null));
        return new ReactionState(counted.reactions(), mine);
    }

    private String requireAllowedEmoji(String emoji) {
        String name = emoji == null ? "" : emoji.strip();
        if (name.isEmpty() || name.length() > 16 || !props.allowedReactions().contains(name)) {
            throw new BizException(ErrorCode.REACTION_EMOJI_INVALID);
        }
        return name;
    }

    private TargetRef requireLiveTarget(long userId, int targetType, long targetId) {
        return switch (targetType) {
            case TARGET_POST -> {
                PostEntity post = postMapper.selectById(targetId);
                if (post == null || post.getStatus() != 0
                        || (post.getVisibility() != 0 && post.getUserId() != userId)) {
                    throw new BizException(ErrorCode.POST_NOT_FOUND);
                }
                yield new TargetRef(post.getUserId(), "动态", "/posts/" + targetId);
            }
            case TARGET_COMMENT -> {
                CommentEntity comment = commentMapper.selectById(targetId);
                if (comment == null || comment.getStatus() != 0) {
                    throw new BizException(ErrorCode.COMMENT_NOT_FOUND);
                }
                yield new TargetRef(comment.getUserId(), "评论", "/posts/" + comment.getPostId());
            }
            case TARGET_TOPIC -> {
                ForumTopicEntity topic = topicMapper.selectById(targetId);
                if (topic == null || topic.getStatus() != 0) {
                    throw new BizException(ErrorCode.TOPIC_NOT_FOUND);
                }
                yield new TargetRef(topic.getUserId(), "主题", "/topics/" + targetId);
            }
            case TARGET_TOPIC_REPLY -> {
                TopicReplyEntity reply = replyMapper.selectById(targetId);
                if (reply == null || reply.getStatus() != 0) {
                    throw new BizException(ErrorCode.REPLY_NOT_FOUND);
                }
                yield new TargetRef(reply.getUserId(), "回复", "/topics/" + reply.getTopicId());
            }
            default -> throw new BizException(ErrorCode.PARAM_INVALID, "反应目标类型取值 1/2/3/4");
        };
    }

    private String nicknameOf(long userId) {
        UserEntity user = userMapper.selectById(userId);
        if (user == null) {
            return "有人";
        }
        return StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
    }

    private record TargetRef(long ownerId, String scene, String link) {
    }
}
