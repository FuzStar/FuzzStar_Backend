package com.fuzzstar.backend.module.interact.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.InteractProperties;
import com.fuzzstar.backend.common.ratelimit.MemoryRateLimiter;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.mapper.UserMapper;
import com.fuzzstar.backend.module.feed.entity.PostEntity;
import com.fuzzstar.backend.module.feed.mapper.PostMapper;
import com.fuzzstar.backend.module.interact.entity.CommentEntity;
import com.fuzzstar.backend.module.interact.entity.FollowEntity;
import com.fuzzstar.backend.module.interact.entity.LikeEntity;
import com.fuzzstar.backend.module.interact.entity.ReactionEntity;
import com.fuzzstar.backend.module.interact.mapper.CommentMapper;
import com.fuzzstar.backend.module.interact.mapper.FollowMapper;
import com.fuzzstar.backend.module.interact.mapper.LikeMapper;
import com.fuzzstar.backend.module.interact.mapper.ReactionMapper;
import com.fuzzstar.backend.module.notify.service.NotificationService;
import com.fuzzstar.backend.module.report.service.MuteService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 点赞、评论与关注。点赞一律幂等切换，不重复累计。
 */
@Service
public class InteractService {

    private final PostMapper postMapper;
    private final CommentMapper commentMapper;
    private final LikeMapper likeMapper;
    private final FollowMapper followMapper;
    private final UserMapper userMapper;
    private final InteractProperties props;
    private final MemoryRateLimiter rateLimiter;
    private final NotificationService notificationService;
    private final ReactionService reactionService;
    private final ReactionMapper reactionMapper;
    private final MentionService mentionService;
    private final MuteService muteService;

    public InteractService(PostMapper postMapper, CommentMapper commentMapper,
                           LikeMapper likeMapper, FollowMapper followMapper,
                           UserMapper userMapper, InteractProperties props,
                           MemoryRateLimiter rateLimiter, NotificationService notificationService,
                           ReactionService reactionService, ReactionMapper reactionMapper,
                           MentionService mentionService, MuteService muteService) {
        this.postMapper = postMapper;
        this.commentMapper = commentMapper;
        this.likeMapper = likeMapper;
        this.followMapper = followMapper;
        this.userMapper = userMapper;
        this.props = props;
        this.rateLimiter = rateLimiter;
        this.notificationService = notificationService;
        this.reactionService = reactionService;
        this.reactionMapper = reactionMapper;
        this.mentionService = mentionService;
        this.muteService = muteService;
    }

    public record LikeResp(boolean liked, long count) {
    }

    public record CommentView(long id, long postId, long userId, String username, String nickname,
                              Long parentId, String content, long likeCount,
                              Map<String, Long> reactions, String myReaction, String createdAt) {
    }

    public record FollowResp(boolean following, long followers) {
    }

    public record FollowStats(long followers, long following) {
    }

    // ---- 点赞 ----

    public LikeResp togglePostLike(long userId, long postId) {
        PostEntity post = requireViewablePost(userId, postId);
        LikeResp resp = toggleLike(userId, LikeEntity.TYPE_POST, postId);
        if (resp.liked() && post.getUserId() != userId) {
            notify(post.getUserId(), NotificationService.TYPE_LIKE,
                    nicknameOf(userId) + " 赞了你的动态", "/posts/" + postId);
        }
        return resp;
    }

    public LikeResp toggleCommentLike(long userId, long commentId) {
        CommentEntity comment = commentMapper.selectById(commentId);
        if (comment == null || comment.getStatus() != 0) {
            throw new BizException(ErrorCode.COMMENT_NOT_FOUND);
        }
        requireViewablePost(userId, comment.getPostId());
        LikeResp resp = toggleLike(userId, LikeEntity.TYPE_COMMENT, commentId);
        if (resp.liked() && comment.getUserId() != userId) {
            notify(comment.getUserId(), NotificationService.TYPE_LIKE,
                    nicknameOf(userId) + " 赞了你的评论", "/posts/" + comment.getPostId());
        }
        return resp;
    }

    private LikeResp toggleLike(long userId, int type, long targetId) {
        LambdaQueryWrapper<LikeEntity> where = new LambdaQueryWrapper<LikeEntity>()
                .eq(LikeEntity::getUserId, userId)
                .eq(LikeEntity::getTargetType, type)
                .eq(LikeEntity::getTargetId, targetId);
        boolean liked;
        if (likeMapper.selectCount(where) > 0) {
            likeMapper.delete(where);
            liked = false;
        } else {
            LikeEntity like = new LikeEntity();
            like.setUserId(userId);
            like.setTargetType(type);
            like.setTargetId(targetId);
            like.setCreatedAt(LocalDateTime.now());
            likeMapper.insert(like);
            liked = true;
        }
        long count = likeMapper.selectCount(new LambdaQueryWrapper<LikeEntity>()
                .eq(LikeEntity::getTargetType, type)
                .eq(LikeEntity::getTargetId, targetId));
        return new LikeResp(liked, count);
    }

    // ---- 评论 ----

    public record CreateCommentCmd(long postId, Long parentId, String content) {
    }

    public CommentView addComment(long userId, CreateCommentCmd cmd) {
        PostEntity post = requireViewablePost(userId, cmd.postId());
        // 动态/评论无版区语境，只受全站禁言约束
        muteService.requireNotMuted(userId, 0);
        if (!rateLimiter.tryAcquire("comment:" + userId,
                java.time.Duration.ofHours(1), props.commentLimit())) {
            throw new BizException(ErrorCode.COMMENT_LIMIT);
        }
        String content = cmd.content() == null ? "" : cmd.content().strip();
        if (content.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "评论内容不能为空");
        }
        if (content.length() > props.maxComment()) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "评论最长 " + props.maxComment() + " 字");
        }
        Long parentId = null;
        if (cmd.parentId() != null) {
            CommentEntity parent = commentMapper.selectById(cmd.parentId());
            if (parent == null || parent.getStatus() != 0
                    || parent.getPostId() != cmd.postId()) {
                throw new BizException(ErrorCode.COMMENT_NOT_FOUND);
            }
            parentId = parent.getId();
        }

        CommentEntity comment = new CommentEntity();
        comment.setPostId(post.getId());
        comment.setUserId(userId);
        comment.setParentId(parentId);
        comment.setContent(content);
        comment.setStatus(0);
        comment.setCreatedAt(LocalDateTime.now());
        commentMapper.insert(comment);
        if (post.getUserId() != userId) {
            notify(post.getUserId(), NotificationService.TYPE_COMMENT,
                    nicknameOf(userId) + " 评论了你的动态", "/posts/" + post.getId());
        }
        if (parentId != null) {
            CommentEntity parent = commentMapper.selectById(parentId);
            if (parent != null && parent.getUserId() != userId
                    && parent.getUserId() != post.getUserId()) {
                notify(parent.getUserId(), NotificationService.TYPE_REPLY,
                        nicknameOf(userId) + " 回复了你的评论", "/posts/" + post.getId());
            }
        }
        mentionService.notifyMentions(userId, content, "评论", "/posts/" + post.getId());
        ReactionService.ReactionState reaction = reactionService.batch(
                ReactionService.TARGET_COMMENT, List.of(comment.getId()), userId)
                .getOrDefault(comment.getId(), new ReactionService.ReactionState(Map.of(), null));
        return toCommentView(comment, userMapper.selectById(userId), 0,
                reaction.reactions(), reaction.mine());
    }

    /** 按评论 id 升序翻页，cursor=0 从头开始 */
    public List<CommentView> listComments(long viewerId, long postId, long cursor, int limit) {
        requireViewablePost(viewerId, postId);
        List<CommentEntity> comments = commentMapper.selectList(
                new LambdaQueryWrapper<CommentEntity>()
                        .eq(CommentEntity::getPostId, postId)
                        .eq(CommentEntity::getStatus, 0)
                        .gt(cursor > 0, CommentEntity::getId, cursor)
                        .orderByAsc(CommentEntity::getId)
                        .last("LIMIT " + limit));
        if (comments.isEmpty()) {
            return List.of();
        }
        List<Long> ids = comments.stream().map(CommentEntity::getId).toList();
        Map<Long, Long> likeCounts = batchLikeCounts(LikeEntity.TYPE_COMMENT, ids);
        Map<Long, UserEntity> users = userMapper.selectBatchIds(
                        comments.stream().map(CommentEntity::getUserId).distinct().toList()).stream()
                .collect(Collectors.toMap(UserEntity::getId, Function.identity()));
        Map<Long, ReactionService.ReactionState> reactions =
                reactionService.batch(ReactionService.TARGET_COMMENT, ids, viewerId);
        return comments.stream()
                .map(c -> {
                    ReactionService.ReactionState reaction = reactions.getOrDefault(
                            c.getId(), new ReactionService.ReactionState(Map.of(), null));
                    return toCommentView(c, users.get(c.getUserId()),
                            likeCounts.getOrDefault(c.getId(), 0L),
                            reaction.reactions(), reaction.mine());
                })
                .toList();
    }

    @Transactional
    public void deleteComment(long userId, long commentId) {
        CommentEntity comment = commentMapper.selectById(commentId);
        if (comment == null || comment.getStatus() != 0) {
            throw new BizException(ErrorCode.COMMENT_NOT_FOUND);
        }
        if (comment.getUserId() != userId) {
            throw new BizException(ErrorCode.COMMENT_NOT_FOUND);
        }
        comment.setStatus(1);
        commentMapper.updateById(comment);
        reactionMapper.delete(new LambdaQueryWrapper<ReactionEntity>()
                .eq(ReactionEntity::getTargetType, ReactionService.TARGET_COMMENT)
                .eq(ReactionEntity::getTargetId, commentId));
    }

    // ---- 关注 ----

    public FollowResp toggleFollow(long followerId, long followeeId) {
        if (followerId == followeeId) {
            throw new BizException(ErrorCode.FOLLOW_SELF);
        }
        UserEntity followee = userMapper.selectById(followeeId);
        if (followee == null || followee.getStatus() != 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "目标用户不存在");
        }
        LambdaQueryWrapper<FollowEntity> where = new LambdaQueryWrapper<FollowEntity>()
                .eq(FollowEntity::getFollowerId, followerId)
                .eq(FollowEntity::getFolloweeId, followeeId);
        boolean following;
        if (followMapper.selectCount(where) > 0) {
            followMapper.delete(where);
            following = false;
        } else {
            FollowEntity follow = new FollowEntity();
            follow.setFollowerId(followerId);
            follow.setFolloweeId(followeeId);
            follow.setCreatedAt(LocalDateTime.now());
            followMapper.insert(follow);
            following = true;
            notify(followeeId, NotificationService.TYPE_FOLLOW,
                    nicknameOf(followerId) + " 关注了你", "/users/" + followerId);
        }
        long followers = followMapper.selectCount(new LambdaQueryWrapper<FollowEntity>()
                .eq(FollowEntity::getFolloweeId, followeeId));
        return new FollowResp(following, followers);
    }

    public FollowStats followStats(long userId) {
        long followers = followMapper.selectCount(new LambdaQueryWrapper<FollowEntity>()
                .eq(FollowEntity::getFolloweeId, userId));
        long following = followMapper.selectCount(new LambdaQueryWrapper<FollowEntity>()
                .eq(FollowEntity::getFollowerId, userId));
        return new FollowStats(followers, following);
    }

    /** 是否已关注，供关注列表与主页展示用 */
    public boolean isFollowing(long followerId, long followeeId) {
        return followMapper.selectCount(new LambdaQueryWrapper<FollowEntity>()
                .eq(FollowEntity::getFollowerId, followerId)
                .eq(FollowEntity::getFolloweeId, followeeId)) > 0;
    }

    // ---- 内部 ----

    /** 自己操作自己的内容不发通知 */
    private void notify(long recipientId, String type, String content, String link) {
        notificationService.create(recipientId, type, content, link);
    }

    private String nicknameOf(long userId) {
        UserEntity user = userMapper.selectById(userId);
        if (user == null) {
            return "有人";
        }
        return StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
    }

    private PostEntity requireViewablePost(long viewerId, long postId) {
        PostEntity post = postMapper.selectById(postId);
        if (post == null || post.getStatus() != 0
                || (post.getVisibility() != 0 && post.getUserId() != viewerId)) {
            throw new BizException(ErrorCode.POST_NOT_FOUND);
        }
        return post;
    }

    private long likeCountOf(int type, long targetId) {
        return likeMapper.selectCount(new LambdaQueryWrapper<LikeEntity>()
                .eq(LikeEntity::getTargetType, type)
                .eq(LikeEntity::getTargetId, targetId));
    }

    /** 按目标批量取点赞数，列表页避免逐条计数 */
    public Map<Long, Long> batchLikeCounts(int type, List<Long> targetIds) {
        if (targetIds.isEmpty()) {
            return Map.of();
        }
        return likeMapper.selectList(new LambdaQueryWrapper<LikeEntity>()
                        .eq(LikeEntity::getTargetType, type)
                        .in(LikeEntity::getTargetId, targetIds))
                .stream()
                .collect(Collectors.groupingBy(LikeEntity::getTargetId, Collectors.counting()));
    }

    /** 按动态批量取点赞数与评论数，供 feed 组装 */
    public Map<Long, long[]> batchPostCounts(List<Long> postIds) {
        if (postIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> likes = batchLikeCounts(LikeEntity.TYPE_POST, postIds);
        Map<Long, Long> comments = commentMapper.selectList(
                        new LambdaQueryWrapper<CommentEntity>()
                                .eq(CommentEntity::getStatus, 0)
                                .in(CommentEntity::getPostId, postIds))
                .stream()
                .collect(Collectors.groupingBy(CommentEntity::getPostId, Collectors.counting()));
        Map<Long, long[]> result = new LinkedHashMap<>();
        for (Long id : postIds) {
            result.put(id, new long[]{likes.getOrDefault(id, 0L), comments.getOrDefault(id, 0L)});
        }
        return result;
    }

    private CommentView toCommentView(CommentEntity comment, UserEntity user, long likeCount,
                                      Map<String, Long> reactions, String myReaction) {
        String username = user == null ? null : user.getUsername();
        String nickname = user == null ? null : user.getNickname();
        return new CommentView(comment.getId(), comment.getPostId(), comment.getUserId(),
                username, nickname, comment.getParentId(), comment.getContent(),
                likeCount, reactions, myReaction,
                comment.getCreatedAt() == null ? null : comment.getCreatedAt().toString());
    }
}
