package com.fuzzstar.backend.module.feed.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.MediaProperties;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.mapper.UserMapper;
import com.fuzzstar.backend.module.feed.entity.PostEntity;
import com.fuzzstar.backend.module.feed.entity.PostMediaEntity;
import com.fuzzstar.backend.module.feed.mapper.PostMapper;
import com.fuzzstar.backend.module.feed.mapper.PostMediaMapper;
import com.fuzzstar.backend.module.interact.service.InteractService;
import com.fuzzstar.backend.module.media.entity.MediaEntity;
import com.fuzzstar.backend.module.media.mapper.MediaMapper;
import com.fuzzstar.backend.module.media.service.MediaService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 动态发布与时间线。时间线用 id 游标分页（keyset），不用 OFFSET。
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
    private final InteractService interactService;

    public PostService(PostMapper postMapper, PostMediaMapper postMediaMapper,
                       MediaMapper mediaMapper, UserMapper userMapper,
                       MediaService mediaService, MediaProperties mediaProps,
                       InteractService interactService) {
        this.postMapper = postMapper;
        this.postMediaMapper = postMediaMapper;
        this.mediaMapper = mediaMapper;
        this.userMapper = userMapper;
        this.mediaService = mediaService;
        this.mediaProps = mediaProps;
        this.interactService = interactService;
    }

    public record MediaItem(long id, String url, String mime, int width, int height) {
    }

    public record FeedItem(long postId, long authorId, String authorName, String authorNickname,
                           String content, List<MediaItem> media, int visibility,
                           long likeCount, long commentCount, String createdAt) {
    }

    public record CreateCmd(String content, Integer visibility, List<Long> mediaIds) {
    }

    @Transactional
    public FeedItem create(long userId, CreateCmd cmd) {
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
        return toFeedItem(post, userMapper.selectById(userId));
    }

    public FeedItem view(long viewerId, long postId) {
        PostEntity post = requireLive(postId);
        if (post.getVisibility() != 0 && post.getUserId() != viewerId) {
            throw new BizException(ErrorCode.POST_NOT_FOUND);
        }
        return toFeedItem(post, userMapper.selectById(post.getUserId()));
    }

    /** 公开广场，cursor=0 表示从头开始 */
    public List<FeedItem> feed(long cursor, int limit) {
        List<PostEntity> posts = postMapper.selectList(new LambdaQueryWrapper<PostEntity>()
                .eq(PostEntity::getStatus, 0)
                .eq(PostEntity::getVisibility, 0)
                .lt(cursor > 0, PostEntity::getId, cursor)
                .orderByDesc(PostEntity::getId)
                .last("LIMIT " + limit));
        return assemble(posts);
    }

    /** 用户主页动态列表；看自己时包含仅自己可见的 */
    public List<FeedItem> byUser(long viewerId, long targetId, long cursor, int limit) {
        boolean self = viewerId == targetId;
        List<PostEntity> posts = postMapper.selectList(new LambdaQueryWrapper<PostEntity>()
                .eq(PostEntity::getUserId, targetId)
                .eq(PostEntity::getStatus, 0)
                .eq(!self, PostEntity::getVisibility, 0)
                .lt(cursor > 0, PostEntity::getId, cursor)
                .orderByDesc(PostEntity::getId)
                .last("LIMIT " + limit));
        return assemble(posts);
    }

    @Transactional
    public void delete(long userId, long postId) {
        PostEntity post = requireLive(postId);
        if (post.getUserId() != userId) {
            throw new BizException(ErrorCode.POST_NOT_FOUND);
        }
        post.setStatus(1);
        postMapper.updateById(post);
        // 引用行随动态一起移除，否则关联的图片永远删不掉
        postMediaMapper.delete(new LambdaQueryWrapper<PostMediaEntity>()
                .eq(PostMediaEntity::getPostId, postId));
    }

    private PostEntity requireLive(long postId) {
        PostEntity post = postMapper.selectById(postId);
        if (post == null || post.getStatus() != 0) {
            throw new BizException(ErrorCode.POST_NOT_FOUND);
        }
        return post;
    }

    /** 批量组装作者与图片信息，避免逐条查询 */
    private List<FeedItem> assemble(List<PostEntity> posts) {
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

        Map<Long, List<PostMediaEntity>> byPost = new LinkedHashMap<>();
        for (PostMediaEntity link : links) {
            byPost.computeIfAbsent(link.getPostId(), k -> new ArrayList<>()).add(link);
        }

        List<FeedItem> items = new ArrayList<>(posts.size());
        Map<Long, long[]> counts = interactService.batchPostCounts(postIds);
        for (PostEntity post : posts) {
            long[] c = counts.getOrDefault(post.getId(), new long[]{0, 0});
            items.add(toFeedItem(post, userMap.get(post.getUserId()),
                    byPost.getOrDefault(post.getId(), Collections.emptyList()), mediaMap, c[0], c[1]));
        }
        return items;
    }

    private FeedItem toFeedItem(PostEntity post, UserEntity author) {
        return toFeedItem(post, author, List.of(), Map.of(), 0, 0);
    }

    private FeedItem toFeedItem(PostEntity post, UserEntity author,
                                List<PostMediaEntity> links, Map<Long, MediaEntity> mediaMap,
                                long likeCount, long commentCount) {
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
                likeCount, commentCount,
                post.getCreatedAt() == null ? null : post.getCreatedAt().toString());
    }
}
