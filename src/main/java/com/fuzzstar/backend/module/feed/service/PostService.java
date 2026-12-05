package com.fuzzstar.backend.module.feed.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.HotProperties;
import com.fuzzstar.backend.common.properties.MediaProperties;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.mapper.UserMapper;
import com.fuzzstar.backend.module.feed.entity.PostEntity;
import com.fuzzstar.backend.module.feed.entity.PostMediaEntity;
import com.fuzzstar.backend.module.feed.mapper.PostMapper;
import com.fuzzstar.backend.module.feed.mapper.PostMediaMapper;
import com.fuzzstar.backend.module.interact.entity.ReactionEntity;
import com.fuzzstar.backend.module.interact.mapper.ReactionMapper;
import com.fuzzstar.backend.module.interact.service.InteractService;
import com.fuzzstar.backend.module.interact.service.MentionService;
import com.fuzzstar.backend.module.interact.service.ReactionService;
import com.fuzzstar.backend.module.media.entity.MediaEntity;
import com.fuzzstar.backend.module.media.mapper.MediaMapper;
import com.fuzzstar.backend.module.media.service.MediaService;
import com.fuzzstar.backend.module.search.service.SearchIndexer;
import com.fuzzstar.backend.module.report.service.MuteService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 动态发布与时间线。时间线用 id 游标分页（keyset），不用 OFFSET；
 * 热门时间线用 (score, id) 双键游标，score 为窗口内点赞与评论加权。
 */
@Service
public class PostService {

    private static final int MAX_CONTENT_LENGTH = 2000;

    private final PostMapper postMapper;
    private final PostMediaMapper postMediaMapper;
    private final MediaMapper mediaMapper;
    private final UserMapper userMapper;
    private final MediaService mediaService;
    private final MediaProperties mediaProps;
    private final HotProperties hotProps;
    private final InteractService interactService;
    private final ReactionService reactionService;
    private final ReactionMapper reactionMapper;
    private final MentionService mentionService;
    private final SearchIndexer searchIndexer;
    private final MuteService muteService;

    public PostService(PostMapper postMapper, PostMediaMapper postMediaMapper,
                       MediaMapper mediaMapper, UserMapper userMapper,
                       MediaService mediaService, MediaProperties mediaProps,
                       HotProperties hotProps, InteractService interactService,
                       ReactionService reactionService, ReactionMapper reactionMapper,
                       MentionService mentionService, SearchIndexer searchIndexer,
                       MuteService muteService) {
        this.postMapper = postMapper;
        this.postMediaMapper = postMediaMapper;
        this.mediaMapper = mediaMapper;
        this.userMapper = userMapper;
        this.mediaService = mediaService;
        this.mediaProps = mediaProps;
        this.hotProps = hotProps;
        this.interactService = interactService;
        this.reactionService = reactionService;
        this.reactionMapper = reactionMapper;
        this.mentionService = mentionService;
        this.searchIndexer = searchIndexer;
        this.muteService = muteService;
    }

    public record MediaItem(long id, String url, String mime, int width, int height) {
    }

    public record FeedItem(long postId, long authorId, String authorName, String authorNickname,
                           String content, List<MediaItem> media, int visibility,
                           long likeCount, long commentCount,
                           Map<String, Long> reactions, String myReaction, long score,
                           String createdAt) {
    }

    public record CreateCmd(String content, Integer visibility, List<Long> mediaIds) {
    }

    @Transactional
    public FeedItem create(long userId, CreateCmd cmd) {
        // 动态无版区语境，只受全站禁言约束
        muteService.requireNotMuted(userId, 0);
        String content = cmd.content() == null ? "" : cmd.content().strip();
        List<Long> mediaIds = cmd.mediaIds() == null ? List.of() : cmd.mediaIds();
        if (content.isEmpty() && mediaIds.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "动态至少要有文字或图片");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new BizException(ErrorCode.PARAM_INVALID, "动态最长 " + MAX_CONTENT_LENGTH + " 字");
        }
        if (mediaIds.size() > mediaProps.perPost()) {
            throw new BizException(ErrorCode.POST_MEDIA_LIMIT);
        }
        int visibility = cmd.visibility() == null ? 0 : cmd.visibility();
        if (visibility != 0 && visibility != 1) {
            throw new BizException(ErrorCode.PARAM_INVALID, "可见性取值 0/1");
        }
        // 图片必须已上传且属于本人，防止拿别人的图拼自己的动态
        if (!mediaIds.isEmpty()) {
            Long owned = mediaMapper.selectCount(new LambdaQueryWrapper<MediaEntity>()
                    .in(MediaEntity::getId, mediaIds)
                    .eq(MediaEntity::getUserId, userId));
            if (owned == null || owned != mediaIds.size()) {
                throw new BizException(ErrorCode.MEDIA_NOT_OWNED);
            }
        }

        PostEntity post = new PostEntity();
        post.setUserId(userId);
        post.setContent(content.isEmpty() ? null : content);
        post.setVisibility(visibility);
        post.setStatus(0);
        post.setCreatedAt(LocalDateTime.now());
        postMapper.insert(post);

        for (int i = 0; i < mediaIds.size(); i++) {
            PostMediaEntity pm = new PostMediaEntity();
            pm.setPostId(post.getId());
            pm.setMediaId(mediaIds.get(i));
            pm.setSort(i);
            postMediaMapper.insert(pm);
        }
        mentionService.notifyMentions(userId, content, "动态", "/posts/" + post.getId());
        searchIndexer.indexPost(post.getId(), userId,
                usernameOf(userMapper.selectById(userId)), content, post.getCreatedAt());
        return toFeedItem(post, userMapper.selectById(userId), List.of(), Map.of(), 0, 0,
                Map.of(), null, 0);
    }

    public FeedItem view(long viewerId, long postId) {
        PostEntity post = requireLive(postId);
        if (post.getVisibility() != 0 && post.getUserId() != viewerId) {
            throw new BizException(ErrorCode.POST_NOT_FOUND);
        }
        return toFeedItem(post, userMapper.selectById(post.getUserId()));
    }

    /** 公开广场，cursor=0 表示从头开始 */
    public List<FeedItem> feed(long viewerId, long cursor) {
        List<PostEntity> posts = postMapper.selectList(new LambdaQueryWrapper<PostEntity>()
                .eq(PostEntity::getStatus, 0)
                .eq(PostEntity::getVisibility, 0)
                .lt(cursor > 0, PostEntity::getId, cursor)
                .orderByDesc(PostEntity::getId)
                .last("LIMIT " + mediaProps.feedSize()));
        return assemble(posts, viewerId, Map.of());
    }

    /**
     * 热门动态，(score, id) 双键游标：cursorScore<=0 表示从头开始。
     * score 随互动实时变化，翻页瞬间计数变动可能造成极少量重漏，属可接受近似。
     */
    public List<FeedItem> hot(long viewerId, long cursorScore, long cursorId) {
        List<Map<String, Object>> rows = postMapper.selectHotPostIds(
                hotProps.days(), hotProps.likeW(), hotProps.commentW(),
                cursorScore, cursorId, mediaProps.feedSize());
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> scores = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            scores.put(((Number) row.get("id")).longValue(),
                    ((Number) row.get("score")).longValue());
        }
        List<PostEntity> posts = postMapper.selectBatchIds(scores.keySet());
        posts.sort((a, b) -> {
            int byScore = Long.compare(scores.getOrDefault(b.getId(), 0L),
                    scores.getOrDefault(a.getId(), 0L));
            return byScore != 0 ? byScore : Long.compare(b.getId(), a.getId());
        });
        return assemble(posts, viewerId, scores);
    }

    /** 用户主页动态列表；看自己时包含仅自己可见的 */
    public List<FeedItem> byUser(long viewerId, long targetId, long cursor) {
        boolean self = viewerId == targetId;
        List<PostEntity> posts = postMapper.selectList(new LambdaQueryWrapper<PostEntity>()
                .eq(PostEntity::getUserId, targetId)
                .eq(PostEntity::getStatus, 0)
                .eq(!self, PostEntity::getVisibility, 0)
                .lt(cursor > 0, PostEntity::getId, cursor)
                .orderByDesc(PostEntity::getId)
                .last("LIMIT " + mediaProps.feedSize()));
        return assemble(posts, viewerId, Map.of());
    }

    @Transactional
    public void delete(long userId, long postId) {
        PostEntity post = requireLive(postId);
        if (post.getUserId() != userId) {
            throw new BizException(ErrorCode.POST_NOT_FOUND);
        }
        post.setStatus(1);
        postMapper.updateById(post);
        // 引用行与反应行随动态一起移除，否则关联的图片永远删不掉、脏数据持续累积
        postMediaMapper.delete(new LambdaQueryWrapper<PostMediaEntity>()
                .eq(PostMediaEntity::getPostId, postId));
        reactionMapper.delete(new LambdaQueryWrapper<ReactionEntity>()
                .eq(ReactionEntity::getTargetType, ReactionService.TARGET_POST)
                .eq(ReactionEntity::getTargetId, postId));
        searchIndexer.deletePost(postId);
    }

    private PostEntity requireLive(long postId) {
        PostEntity post = postMapper.selectById(postId);
        if (post == null || post.getStatus() != 0) {
            throw new BizException(ErrorCode.POST_NOT_FOUND);
        }
        return post;
    }

    private String usernameOf(UserEntity user) {
        return user == null ? "" : user.getUsername();
    }

    /** 批量组装作者与图片信息，避免逐条查询 */
    private List<FeedItem> assemble(List<PostEntity> posts, long viewerId, Map<Long, Long> scores) {
        if (posts.isEmpty()) {
            return List.of();
        }
        List<Long> postIds = posts.stream().map(PostEntity::getId).toList();
        List<PostMediaEntity> links = postMediaMapper.selectList(
                new LambdaQueryWrapper<PostMediaEntity>()
                        .in(PostMediaEntity::getPostId, postIds)
                        .orderByAsc(PostMediaEntity::getSort));
        List<Long> mediaIds = links.stream().map(PostMediaEntity::getMediaId).toList();
        Map<Long, MediaEntity> mediaMap = mediaIds.isEmpty()
                ? Map.of()
                : mediaService.listByIds(mediaIds).stream()
                        .collect(LinkedHashMap::new, (m, e) -> m.put(e.getId(), e), Map::putAll);
        Map<Long, UserEntity> userMap = userMapper.selectBatchIds(
                        posts.stream().map(PostEntity::getUserId).distinct().toList()).stream()
                .collect(LinkedHashMap::new, (m, e) -> m.put(e.getId(), e), Map::putAll);

        Map<Long, List<PostMediaEntity>> byPost = new HashMap<>();
        for (PostMediaEntity link : links) {
            byPost.computeIfAbsent(link.getPostId(), k -> new ArrayList<>()).add(link);
        }

        List<FeedItem> items = new ArrayList<>(posts.size());
        Map<Long, long[]> counts = interactService.batchPostCounts(postIds);
        Map<Long, ReactionService.ReactionState> reactions =
                reactionService.batch(ReactionService.TARGET_POST, postIds, viewerId);
        for (PostEntity post : posts) {
            long[] c = counts.getOrDefault(post.getId(), new long[]{0, 0});
            ReactionService.ReactionState reaction =
                    reactions.getOrDefault(post.getId(), new ReactionService.ReactionState(Map.of(), null));
            items.add(toFeedItem(post, userMap.get(post.getUserId()),
                    byPost.getOrDefault(post.getId(), Collections.emptyList()), mediaMap,
                    c[0], c[1], reaction.reactions(), reaction.mine(),
                    scores.getOrDefault(post.getId(), 0L)));
        }
        return items;
    }

    private FeedItem toFeedItem(PostEntity post, UserEntity author) {
        return toFeedItem(post, author, List.of(), Map.of(), 0, 0, Map.of(), null, 0);
    }

    private FeedItem toFeedItem(PostEntity post, UserEntity author,
                                List<PostMediaEntity> links, Map<Long, MediaEntity> mediaMap,
                                long likeCount, long commentCount,
                                Map<String, Long> reactions, String myReaction, long score) {
        List<MediaItem> media = links.stream()
                .map(l -> {
                    MediaEntity m = mediaMap.get(l.getMediaId());
                    return m == null ? null : new MediaItem(m.getId(), "/media/" + m.getStorageName(),
                            m.getMime(), m.getWidth(), m.getHeight());
                })
                .filter(Objects::nonNull)
                .toList();
        return new FeedItem(post.getId(), post.getUserId(),
                author == null ? null : author.getUsername(),
                author == null ? null : author.getNickname(),
                post.getContent(), media, post.getVisibility(),
                likeCount, commentCount, reactions, myReaction, score,
                post.getCreatedAt() == null ? null : post.getCreatedAt().toString());
    }
}
