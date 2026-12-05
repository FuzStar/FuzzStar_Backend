package com.fuzzstar.backend.module.forum.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.ForumProperties;
import com.fuzzstar.backend.common.properties.HotProperties;
import com.fuzzstar.backend.common.access.AccessControl;
import com.fuzzstar.backend.common.access.Permissions;
import com.fuzzstar.backend.common.ratelimit.MemoryRateLimiter;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.mapper.UserMapper;
import com.fuzzstar.backend.module.forum.entity.BookmarkEntity;
import com.fuzzstar.backend.module.forum.entity.ContentRevisionEntity;
import com.fuzzstar.backend.module.forum.entity.ForumSectionEntity;
import com.fuzzstar.backend.module.forum.entity.ForumTopicEntity;
import com.fuzzstar.backend.module.forum.entity.TagEntity;
import com.fuzzstar.backend.module.forum.entity.TopicReplyEntity;
import com.fuzzstar.backend.module.forum.entity.TopicSolutionEntity;
import com.fuzzstar.backend.module.forum.entity.TopicTagEntity;
import com.fuzzstar.backend.module.report.service.MuteService;
import com.fuzzstar.backend.module.forum.mapper.BookmarkMapper;
import com.fuzzstar.backend.module.forum.mapper.ContentRevisionMapper;
import com.fuzzstar.backend.module.forum.mapper.ForumSectionMapper;
import com.fuzzstar.backend.module.forum.mapper.ForumTopicMapper;
import com.fuzzstar.backend.module.forum.mapper.TagMapper;
import com.fuzzstar.backend.module.forum.mapper.TopicReplyMapper;
import com.fuzzstar.backend.module.forum.mapper.TopicSolutionMapper;
import com.fuzzstar.backend.module.forum.mapper.TopicTagMapper;
import com.fuzzstar.backend.module.interact.entity.LikeEntity;
import com.fuzzstar.backend.module.interact.mapper.LikeMapper;
import com.fuzzstar.backend.module.interact.service.MentionService;
import com.fuzzstar.backend.module.interact.service.ReactionService;
import com.fuzzstar.backend.module.notify.service.NotificationService;
import com.fuzzstar.backend.module.search.service.SearchIndexer;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 论坛版区、主题帖与楼层回复。正文一律存 Markdown 原文，由前端渲染。
 * 楼层号取自主题回复计数原子递增后的新值，软删楼层留洞，符合论坛习惯。
 */
@Service
public class ForumService {

    public static final int BOOKMARK_TOPIC = 1;
    public static final int REV_TARGET_TOPIC = 1;
    public static final int REV_TARGET_REPLY = 2;

    private final ForumSectionMapper sectionMapper;
    private final TagMapper tagMapper;
    private final TopicTagMapper topicTagMapper;
    private final ForumTopicMapper topicMapper;
    private final TopicReplyMapper replyMapper;
    private final BookmarkMapper bookmarkMapper;
    private final ContentRevisionMapper revisionMapper;
    private final TopicSolutionMapper solutionMapper;
    private final LikeMapper likeMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;
    private final ReactionService reactionService;
    private final MentionService mentionService;
    private final SearchIndexer searchIndexer;
    private final MuteService muteService;
    private final AccessControl access;
    private final ForumProperties props;
    private final HotProperties hotProps;
    private final MemoryRateLimiter rateLimiter;

    public ForumService(ForumSectionMapper sectionMapper, TagMapper tagMapper,
                        TopicTagMapper topicTagMapper, ForumTopicMapper topicMapper,
                        TopicReplyMapper replyMapper, BookmarkMapper bookmarkMapper,
                        ContentRevisionMapper revisionMapper, TopicSolutionMapper solutionMapper,
                        LikeMapper likeMapper, UserMapper userMapper,
                        NotificationService notificationService,
                        ReactionService reactionService, MentionService mentionService,
                        SearchIndexer searchIndexer, MuteService muteService,
                        ForumProperties props, HotProperties hotProps,
                        AccessControl access, MemoryRateLimiter rateLimiter) {
        this.sectionMapper = sectionMapper;
        this.tagMapper = tagMapper;
        this.topicTagMapper = topicTagMapper;
        this.topicMapper = topicMapper;
        this.replyMapper = replyMapper;
        this.bookmarkMapper = bookmarkMapper;
        this.revisionMapper = revisionMapper;
        this.solutionMapper = solutionMapper;
        this.likeMapper = likeMapper;
        this.userMapper = userMapper;
        this.notificationService = notificationService;
        this.reactionService = reactionService;
        this.mentionService = mentionService;
        this.searchIndexer = searchIndexer;
        this.muteService = muteService;
        this.props = props;
        this.hotProps = hotProps;
        this.access = access;
        this.rateLimiter = rateLimiter;
    }

    // ---- 视图与命令 ----

    public record SectionView(long id, String name, String description, int sortOrder,
                              long topicCount, String createdAt, int status) {
    }

    public record TopicSummary(long id, long sectionId, long authorId, String username, String nickname,
                               String title, List<String> tags, boolean pinned, boolean locked,
                               long replyCount, long likeCount,
                               Map<String, Long> reactions, String myReaction,
                               long viewCount, long score,
                               boolean solved, String lastReplyAt, String createdAt) {
    }

    public record TopicDetail(long id, long sectionId, long authorId, String username, String nickname,
                              String title, String contentMd, List<String> tags, boolean pinned,
                              boolean locked, long replyCount, long likeCount,
                              Map<String, Long> reactions, String myReaction,
                              long viewCount, Long solvedReplyId,
                              String lastReplyAt, String createdAt, String updatedAt) {
    }

    public record SectionTopicsPage(List<TopicSummary> pinned, List<TopicSummary> items,
                                    String nextCursor) {
    }

    public record ReplyView(long id, long topicId, long authorId, String username, String nickname,
                            Long replyToId, int floorNo, String contentMd, long likeCount,
                            Map<String, Long> reactions, String myReaction, boolean accepted,
                            String createdAt) {
    }

    public record RevisionView(long id, int targetType, long targetId, long editorId, String editorName,
                               String oldTitle, String oldContent, String reason, String createdAt) {
    }

    public record LikeResp(boolean liked, long count) {
    }

    public record BookmarkResp(boolean bookmarked) {
    }

    public record CreateSectionCmd(String name, String description, Integer sortOrder) {
    }

    public record UpdateSectionCmd(String name, String description, Integer sortOrder, Integer status) {
    }

    public record CreateTopicCmd(long sectionId, String title, String contentMd, List<String> tags) {
    }

    public record UpdateTopicCmd(String title, String contentMd, List<String> tags, String reason) {
    }

    public record CreateReplyCmd(String contentMd, Long replyToId) {
    }

    public record UpdateReplyCmd(String contentMd, String reason) {
    }

    public record SetFlagCmd(Boolean value) {
    }

    // ---- 版区 ----

    public List<SectionView> listSections(boolean includeHidden) {
        List<ForumSectionEntity> rows = sectionMapper.selectList(
                new LambdaQueryWrapper<ForumSectionEntity>()
                        .eq(!includeHidden, ForumSectionEntity::getStatus, 0)
                        .orderByAsc(ForumSectionEntity::getSortOrder)
                        .orderByAsc(ForumSectionEntity::getId));
        Map<Long, Long> counts = topicCountsBySection();
        return rows.stream().map(s -> new SectionView(s.getId(), s.getName(), s.getDescription(),
                s.getSortOrder() == null ? 0 : s.getSortOrder(),
                counts.getOrDefault(s.getId(), 0L), ts(s.getCreatedAt()),
                s.getStatus() == null ? 0 : s.getStatus())).toList();
    }

    /** 版区主题计数，一次分组查询取全量 */
    private Map<Long, Long> topicCountsBySection() {
        List<Map<String, Object>> rows = topicMapper.selectMaps(new QueryWrapper<ForumTopicEntity>()
                .select("section_id", "COUNT(*) AS cnt")
                .eq("status", 0)
                .groupBy("section_id"));
        Map<Long, Long> result = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object sectionId = row.get("section_id");
            if (sectionId == null) {
                sectionId = row.get("SECTION_ID");
            }
            Object cnt = row.get("cnt");
            if (cnt == null) {
                cnt = row.get("CNT");
            }
            if (sectionId != null && cnt != null) {
                result.put(((Number) sectionId).longValue(), ((Number) cnt).longValue());
            }
        }
        return result;
    }

    @Transactional
    public SectionView createSection(long adminId, CreateSectionCmd cmd) {
        String name = requireText(cmd.name(), 32, "版区名称必填且不超过 32 字");
        Long dup = sectionMapper.selectCount(new LambdaQueryWrapper<ForumSectionEntity>()
                .eq(ForumSectionEntity::getName, name));
        if (dup > 0) {
            throw new BizException(ErrorCode.SECTION_EXISTS);
        }
        String description = cmd.description() == null ? null : cmd.description().strip();
        if (description != null && description.length() > 200) {
            throw new BizException(ErrorCode.PARAM_INVALID, "版区简介不超过 200 字");
        }
        ForumSectionEntity section = new ForumSectionEntity();
        section.setName(name);
        section.setDescription(description == null || description.isEmpty() ? null : description);
        section.setSortOrder(cmd.sortOrder() == null ? 0 : cmd.sortOrder());
        section.setStatus(0);
        section.setCreatedAt(LocalDateTime.now());
        sectionMapper.insert(section);
        return new SectionView(section.getId(), section.getName(), section.getDescription(),
                section.getSortOrder(), 0, ts(section.getCreatedAt()),
                section.getStatus() == null ? 0 : section.getStatus());
    }

    @Transactional
    public SectionView updateSection(long adminId, long sectionId, UpdateSectionCmd cmd) {
        ForumSectionEntity section = sectionMapper.selectById(sectionId);
        if (section == null) {
            throw new BizException(ErrorCode.SECTION_NOT_FOUND);
        }
        if (cmd.name() != null) {
            String name = requireText(cmd.name(), 32, "版区名称必填且不超过 32 字");
            if (!name.equals(section.getName())) {
                Long dup = sectionMapper.selectCount(new LambdaQueryWrapper<ForumSectionEntity>()
                        .eq(ForumSectionEntity::getName, name));
                if (dup > 0) {
                    throw new BizException(ErrorCode.SECTION_EXISTS);
                }
                section.setName(name);
            }
        }
        if (cmd.description() != null) {
            String description = cmd.description().strip();
            if (description.length() > 200) {
                throw new BizException(ErrorCode.PARAM_INVALID, "版区简介不超过 200 字");
            }
            section.setDescription(description.isEmpty() ? null : description);
        }
        if (cmd.sortOrder() != null) {
            section.setSortOrder(cmd.sortOrder());
        }
        if (cmd.status() != null) {
            if (cmd.status() != 0 && cmd.status() != 1) {
                throw new BizException(ErrorCode.PARAM_INVALID, "版区状态取值 0/1");
            }
            section.setStatus(cmd.status());
        }
        sectionMapper.updateById(section);
        return toSectionView(section);
    }

    private SectionView toSectionView(ForumSectionEntity section) {
        return new SectionView(section.getId(), section.getName(), section.getDescription(),
                section.getSortOrder() == null ? 0 : section.getSortOrder(),
                topicCountsBySection().getOrDefault(section.getId(), 0L), ts(section.getCreatedAt()),
                section.getStatus() == null ? 0 : section.getStatus());
    }

    private ForumSectionEntity requireSectionVisible(long viewerId, Long sectionId) {
        ForumSectionEntity section = sectionMapper.selectById(sectionId);
        if (section == null) {
            throw new BizException(ErrorCode.SECTION_NOT_FOUND);
        }
        boolean hidden = section.getStatus() != null && section.getStatus() != 0;
        if (hidden && !access.has(viewerId, Permissions.FORUM_SECTION_MANAGE)
                && !access.hasForSection(viewerId, Permissions.MODERATION_CONTENT_DELETE, section.getId())) {
            throw new BizException(ErrorCode.SECTION_NOT_FOUND);
        }
        return section;
    }

    // ---- 主题 ----

    @Transactional
    public TopicDetail createTopic(long userId, CreateTopicCmd cmd) {
        requireSectionVisible(userId, cmd.sectionId());
        muteService.requireNotMuted(userId, cmd.sectionId());
        if (!rateLimiter.tryAcquire("forum-topic:" + userId, Duration.ofHours(1), props.topicLimit())) {
            throw new BizException(ErrorCode.TOPIC_LIMIT);
        }
        String title = requireText(cmd.title(), props.titleMax(),
                "标题必填且不超过 " + props.titleMax() + " 字");
        String content = requireText(cmd.contentMd(), props.contentMax(),
                "正文必填且不超过 " + props.contentMax() + " 字");
        List<String> tags = normalizeTags(cmd.tags());

        ForumTopicEntity topic = new ForumTopicEntity();
        topic.setSectionId(cmd.sectionId());
        topic.setUserId(userId);
        topic.setTitle(title);
        topic.setContentMd(content);
        topic.setIsPinned(0);
        topic.setIsLocked(0);
        topic.setReplyCount(0);
        topic.setViewCount(0L);
        topic.setStatus(0);
        topic.setCreatedAt(LocalDateTime.now());
        topicMapper.insert(topic);
        applyTags(topic.getId(), tags);
        mentionService.notifyMentions(userId, content, "主题", "/topics/" + topic.getId());
        searchIndexer.indexTopic(topic.getId(), topic.getSectionId(), userId,
                usernameOf(userMapper.selectById(userId)), title, content, tags, topic.getCreatedAt());
        return toTopicDetail(topic, userMapper.selectById(userId), userId);
    }

    public SectionTopicsPage listTopics(long viewerId, long sectionId, long cursor) {
        requireSectionVisible(viewerId, sectionId);
        List<ForumTopicEntity> pinnedRows = cursor == 0
                ? topicMapper.selectList(new LambdaQueryWrapper<ForumTopicEntity>()
                        .eq(ForumTopicEntity::getSectionId, sectionId)
                        .eq(ForumTopicEntity::getStatus, 0)
                        .eq(ForumTopicEntity::getIsPinned, 1)
                        .orderByDesc(ForumTopicEntity::getId))
                : List.of();
        // 置顶帖只出现在第一页，正文列表恒排除置顶，游标翻页不混排
        List<ForumTopicEntity> items = topicMapper.selectList(new LambdaQueryWrapper<ForumTopicEntity>()
                .eq(ForumTopicEntity::getSectionId, sectionId)
                .eq(ForumTopicEntity::getStatus, 0)
                .eq(ForumTopicEntity::getIsPinned, 0)
                .lt(cursor > 0, ForumTopicEntity::getId, cursor)
                .orderByDesc(ForumTopicEntity::getId)
                .last("LIMIT " + props.page()));
        long nextCursor = items.size() == props.page()
                ? items.get(items.size() - 1).getId() : 0;
        return new SectionTopicsPage(assembleSummaries(pinnedRows, viewerId, Map.of()),
                assembleSummaries(items, viewerId, Map.of()), String.valueOf(nextCursor));
    }

    /**
     * 版区热门主题，(score, id) 双键游标：cursorScore<=0 从头开始。
     * score = 窗口内点赞*likeWeight + 回复数*commentWeight；置顶帖不参与热门流。
     */
    public SectionTopicsPage listTopicsHot(long viewerId, long sectionId,
                                           long cursorScore, long cursorId) {
        requireSectionVisible(viewerId, sectionId);
        List<Map<String, Object>> rows = topicMapper.selectHotTopicIds(
                sectionId, hotProps.days(), hotProps.likeW(), hotProps.commentW(),
                cursorScore, cursorId, props.page());
        List<ForumTopicEntity> items;
        Map<Long, Long> scores = new LinkedHashMap<>();
        if (rows.isEmpty()) {
            items = List.of();
        } else {
            for (Map<String, Object> row : rows) {
                scores.put(((Number) row.get("id")).longValue(),
                        ((Number) row.get("score")).longValue());
            }
            items = topicMapper.selectBatchIds(scores.keySet());
            items.sort((a, b) -> {
                int byScore = Long.compare(scores.getOrDefault(b.getId(), 0L),
                        scores.getOrDefault(a.getId(), 0L));
                return byScore != 0 ? byScore : Long.compare(b.getId(), a.getId());
            });
        }
        Map.Entry<Long, Long> last = scores.isEmpty()
                ? null : scores.entrySet().stream().reduce((a, b) -> b).get();
        String nextCursor = last == null ? "0" : last.getKey() + ":" + last.getValue();
        return new SectionTopicsPage(List.of(),
                assembleSummaries(items, viewerId, scores), nextCursor);
    }

    public TopicDetail viewTopic(long viewerId, long topicId) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        requireSectionVisible(viewerId, topic.getSectionId());
        // 浏览计数直接累加，防刷依赖后续专项处理
        topicMapper.update(null, new LambdaUpdateWrapper<ForumTopicEntity>()
                .eq(ForumTopicEntity::getId, topicId)
                .setSql("view_count = view_count + 1"));
        topic.setViewCount((topic.getViewCount() == null ? 0 : topic.getViewCount()) + 1);
        return toTopicDetail(topic, userMapper.selectById(topic.getUserId()), viewerId);
    }

    @Transactional
    public TopicDetail updateTopic(long userId, long topicId, UpdateTopicCmd cmd) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        requireSectionVisible(userId, topic.getSectionId());
        boolean manager = topic.getUserId() == userId
                || access.hasForSection(userId, Permissions.MODERATION_CONTENT_MANAGE, topic.getSectionId());
        if (!manager) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        String newTitle = cmd.title() == null ? topic.getTitle()
                : requireText(cmd.title(), props.titleMax(),
                        "标题必填且不超过 " + props.titleMax() + " 字");
        String newContent = cmd.contentMd() == null ? topic.getContentMd()
                : requireText(cmd.contentMd(), props.contentMax(),
                        "正文必填且不超过 " + props.contentMax() + " 字");
        boolean contentChanged = !newTitle.equals(topic.getTitle())
                || !newContent.equals(topic.getContentMd());
        if (contentChanged) {
            // 改动前先存档，供编辑历史回溯
            saveRevision(REV_TARGET_TOPIC, topicId, userId, topic.getTitle(),
                    topic.getContentMd(), cmd.reason());
            topic.setTitle(newTitle);
            topic.setContentMd(newContent);
            topicMapper.updateById(topic);
            searchIndexer.indexTopic(topicId, topic.getSectionId(), topic.getUserId(),
                    usernameOf(userMapper.selectById(topic.getUserId())), newTitle, newContent,
                    loadTagNames(List.of(topicId)).getOrDefault(topicId, List.of()),
                    topic.getCreatedAt());
        }
        if (cmd.tags() != null) {
            List<String> tags = normalizeTags(cmd.tags());
            topicTagMapper.delete(new LambdaQueryWrapper<TopicTagEntity>()
                    .eq(TopicTagEntity::getTopicId, topicId));
            applyTags(topicId, tags);
        }
        return toTopicDetail(topic, userMapper.selectById(topic.getUserId()), userId);
    }

    @Transactional
    public void deleteTopic(long userId, long topicId) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        if (topic.getUserId() != userId
                && !access.hasForSection(userId, Permissions.MODERATION_CONTENT_DELETE, topic.getSectionId())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        removeTopic(topic);
    }

    /** 举报成立后的处置入口，仅治理模块调用 */
    @Transactional
    public void removeTopicForModeration(long topicId) {
        ForumTopicEntity topic = topicMapper.selectById(topicId);
        if (topic == null || topic.getStatus() != 0) {
            return;
        }
        removeTopic(topic);
    }

    private void removeTopic(ForumTopicEntity topic) {
        topic.setStatus(1);
        topicMapper.updateById(topic);
        topicTagMapper.delete(new LambdaQueryWrapper<TopicTagEntity>()
                .eq(TopicTagEntity::getTopicId, topic.getId()));
        bookmarkMapper.delete(new LambdaQueryWrapper<BookmarkEntity>()
                .eq(BookmarkEntity::getTargetType, BOOKMARK_TOPIC)
                .eq(BookmarkEntity::getTargetId, topic.getId()));
        solutionMapper.deleteById(topic.getId());
        searchIndexer.deleteTopic(topic.getId());
    }

    public void setPinned(long adminId, long topicId, boolean pinned) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        access.requireForSection(adminId, Permissions.FORUM_TOPIC_PIN, topic.getSectionId());
        topic.setIsPinned(pinned ? 1 : 0);
        topicMapper.updateById(topic);
    }

    public void setLocked(long adminId, long topicId, boolean locked) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        access.requireForSection(adminId, Permissions.FORUM_TOPIC_LOCK, topic.getSectionId());
        topic.setIsLocked(locked ? 1 : 0);
        topicMapper.updateById(topic);
    }

    public boolean topicExists(long topicId) {
        ForumTopicEntity topic = topicMapper.selectById(topicId);
        return topic != null && topic.getStatus() == 0;
    }

    // ---- 回复 ----

    @Transactional
    public ReplyView addReply(long userId, long topicId, CreateReplyCmd cmd) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        requireSectionVisible(userId, topic.getSectionId());
        muteService.requireNotMuted(userId, topic.getSectionId());
        if (topic.getIsLocked() != null && topic.getIsLocked() == 1) {
            throw new BizException(ErrorCode.TOPIC_LOCKED);
        }
        if (!rateLimiter.tryAcquire("forum-reply:" + userId, Duration.ofHours(1), props.replyLimit())) {
            throw new BizException(ErrorCode.REPLY_LIMIT);
        }
        String content = requireText(cmd.contentMd(), props.contentMax(),
                "回复内容必填且不超过 " + props.contentMax() + " 字");
        TopicReplyEntity quoted = null;
        if (cmd.replyToId() != null) {
            quoted = replyMapper.selectById(cmd.replyToId());
            if (quoted == null || quoted.getStatus() != 0
                    || quoted.getTopicId() != topicId) {
                throw new BizException(ErrorCode.REPLY_NOT_FOUND);
            }
        }

        // 回复计数原子递增，新值即楼层号，并发下不重号
        topicMapper.update(null, new LambdaUpdateWrapper<ForumTopicEntity>()
                .eq(ForumTopicEntity::getId, topicId)
                .setSql("reply_count = reply_count + 1")
                .set(ForumTopicEntity::getLastReplyAt, LocalDateTime.now()));
        int floorNo = topicMapper.selectById(topicId).getReplyCount();

        TopicReplyEntity reply = new TopicReplyEntity();
        reply.setTopicId(topicId);
        reply.setUserId(userId);
        reply.setReplyToId(quoted == null ? null : quoted.getId());
        reply.setFloorNo(floorNo);
        reply.setContentMd(content);
        reply.setStatus(0);
        reply.setCreatedAt(LocalDateTime.now());
        replyMapper.insert(reply);

        if (topic.getUserId() != userId) {
            notify(topic.getUserId(), NotificationService.TYPE_COMMENT,
                    nicknameOf(userId) + " 回复了你的主题「" + topic.getTitle() + "」",
                    "/topics/" + topicId);
        }
        if (quoted != null && quoted.getUserId() != userId
                && quoted.getUserId() != topic.getUserId()) {
            notify(quoted.getUserId(), NotificationService.TYPE_REPLY,
                    nicknameOf(userId) + " 回复了你在主题中的回复", "/topics/" + topicId);
        }
        mentionService.notifyMentions(userId, content, "回复", "/topics/" + topicId);
        searchIndexer.indexReply(reply.getId(), topicId, topic.getSectionId(), floorNo,
                userId, usernameOf(userMapper.selectById(userId)), content, reply.getCreatedAt());
        ReactionService.ReactionState reaction = reactionService.batch(
                ReactionService.TARGET_TOPIC_REPLY, List.of(reply.getId()), userId)
                .getOrDefault(reply.getId(), new ReactionService.ReactionState(Map.of(), null));
        return toReplyView(reply, userMapper.selectById(userId),
                likeCountOf(LikeEntity.TYPE_TOPIC_REPLY, reply.getId()),
                reaction.reactions(), reaction.mine(), false);
    }

    public List<ReplyView> listReplies(long viewerId, long topicId, long cursor) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        requireSectionVisible(viewerId, topic.getSectionId());
        List<TopicReplyEntity> replies = replyMapper.selectList(
                new LambdaQueryWrapper<TopicReplyEntity>()
                        .eq(TopicReplyEntity::getTopicId, topicId)
                        .eq(TopicReplyEntity::getStatus, 0)
                        .gt(cursor > 0, TopicReplyEntity::getId, cursor)
                        .orderByAsc(TopicReplyEntity::getId)
                        .last("LIMIT " + props.page()));
        if (replies.isEmpty()) {
            return List.of();
        }
        Long solutionReplyId = solutionReplyOf(topicId);
        Map<Long, UserEntity> users = loadUsers(replies.stream()
                .map(TopicReplyEntity::getUserId).toList());
        Map<Long, Long> likes = likeCounts(LikeEntity.TYPE_TOPIC_REPLY, replies.stream()
                .map(TopicReplyEntity::getId).toList());
        Map<Long, ReactionService.ReactionState> reactions = reactionService.batch(
                ReactionService.TARGET_TOPIC_REPLY, replies.stream()
                        .map(TopicReplyEntity::getId).toList(), viewerId);
        return replies.stream()
                .map(r -> {
                    ReactionService.ReactionState reaction = reactions.getOrDefault(
                            r.getId(), new ReactionService.ReactionState(Map.of(), null));
                    return toReplyView(r, users.get(r.getUserId()),
                            likes.getOrDefault(r.getId(), 0L),
                            reaction.reactions(), reaction.mine(),
                            r.getId().equals(solutionReplyId));
                })
                .toList();
    }

    @Transactional
    public ReplyView updateReply(long userId, long replyId, UpdateReplyCmd cmd) {
        TopicReplyEntity reply = requireLiveReply(replyId);
        ForumTopicEntity topic = requireLiveTopic(reply.getTopicId());
        requireSectionVisible(userId, topic.getSectionId());
        if (reply.getUserId() != userId
                && !access.hasForSection(userId, Permissions.MODERATION_CONTENT_MANAGE, topic.getSectionId())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        String content = requireText(cmd.contentMd(), props.contentMax(),
                "回复内容必填且不超过 " + props.contentMax() + " 字");
        if (!content.equals(reply.getContentMd())) {
            saveRevision(REV_TARGET_REPLY, replyId, userId, null, reply.getContentMd(), cmd.reason());
            reply.setContentMd(content);
            replyMapper.updateById(reply);
            searchIndexer.indexReply(replyId, reply.getTopicId(),
                    requireLiveTopic(reply.getTopicId()).getSectionId(),
                    reply.getFloorNo() == null ? 0 : reply.getFloorNo(),
                    reply.getUserId(), usernameOf(userMapper.selectById(reply.getUserId())),
                    content, reply.getCreatedAt());
        }
        ReactionService.ReactionState reaction = reactionService.batch(
                ReactionService.TARGET_TOPIC_REPLY, List.of(replyId), userId)
                .getOrDefault(replyId, new ReactionService.ReactionState(Map.of(), null));
        boolean accepted = requireSolutionReply(reply.getTopicId()) == replyId;
        return toReplyView(reply, userMapper.selectById(reply.getUserId()),
                likeCountOf(LikeEntity.TYPE_TOPIC_REPLY, replyId),
                reaction.reactions(), reaction.mine(), accepted);
    }

    /** 采纳答案：仅主题作者或管理员，重复采纳即换答案 */
    @Transactional
    public void acceptSolution(long userId, long topicId, long replyId) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        requireSectionVisible(userId, topic.getSectionId());
        if (topic.getUserId() != userId
                && !access.hasForSection(userId, Permissions.MODERATION_CONTENT_MANAGE, topic.getSectionId())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        TopicReplyEntity reply = requireLiveReply(replyId);
        if (reply.getTopicId() != topicId) {
            throw new BizException(ErrorCode.REPLY_NOT_FOUND);
        }
        Long previous = solutionReplyOf(topicId);
        TopicSolutionEntity solution = new TopicSolutionEntity();
        solution.setTopicId(topicId);
        solution.setReplyId(replyId);
        solution.setSolvedBy(userId);
        solution.setSolvedAt(LocalDateTime.now());
        solutionMapper.delete(new LambdaQueryWrapper<TopicSolutionEntity>()
                .eq(TopicSolutionEntity::getTopicId, topicId));
        solutionMapper.insert(solution);
        if (reply.getUserId() != userId && !reply.getId().equals(previous)) {
            notify(reply.getUserId(), NotificationService.TYPE_SOLVED,
                    nicknameOf(userId) + " 采纳了你在主题「" + topic.getTitle() + "」中的回复",
                    "/topics/" + topicId);
        }
    }

    @Transactional
    public void unacceptSolution(long userId, long topicId) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        if (topic.getUserId() != userId
                && !access.hasForSection(userId, Permissions.MODERATION_CONTENT_MANAGE, topic.getSectionId())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        Long removed = solutionMapper.selectCount(new LambdaQueryWrapper<TopicSolutionEntity>()
                .eq(TopicSolutionEntity::getTopicId, topicId));
        if (removed == null || removed == 0) {
            throw new BizException(ErrorCode.SOLUTION_NOT_FOUND);
        }
        solutionMapper.delete(new LambdaQueryWrapper<TopicSolutionEntity>()
                .eq(TopicSolutionEntity::getTopicId, topicId));
    }

    @Transactional
    public void deleteReply(long userId, long replyId) {
        TopicReplyEntity reply = requireLiveReply(replyId);
        ForumTopicEntity topic = requireLiveTopic(reply.getTopicId());
        if (reply.getUserId() != userId
                && !access.hasForSection(userId, Permissions.MODERATION_CONTENT_DELETE, topic.getSectionId())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        reply.setStatus(1);
        replyMapper.updateById(reply);
        // 被采纳的回复被删时，同步取消采纳
        solutionMapper.delete(new LambdaQueryWrapper<TopicSolutionEntity>()
                .eq(TopicSolutionEntity::getReplyId, replyId));
        searchIndexer.deleteReply(replyId);
    }

    /** 举报成立后的处置入口，仅治理模块调用 */
    @Transactional
    public void removeReplyForModeration(long replyId) {
        TopicReplyEntity reply = replyMapper.selectById(replyId);
        if (reply == null || reply.getStatus() != 0) {
            return;
        }
        reply.setStatus(1);
        replyMapper.updateById(reply);
        searchIndexer.deleteReply(replyId);
    }

    public boolean replyExists(long replyId) {
        TopicReplyEntity reply = replyMapper.selectById(replyId);
        return reply != null && reply.getStatus() == 0;
    }

    // ---- 点赞与收藏 ----

    public LikeResp toggleTopicLike(long userId, long topicId) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        requireSectionVisible(userId, topic.getSectionId());
        LikeResp resp = toggleLike(userId, LikeEntity.TYPE_TOPIC, topicId);
        if (resp.liked() && topic.getUserId() != userId) {
            notify(topic.getUserId(), NotificationService.TYPE_LIKE,
                    nicknameOf(userId) + " 赞了你的主题「" + topic.getTitle() + "」",
                    "/topics/" + topicId);
        }
        return resp;
    }

    public LikeResp toggleReplyLike(long userId, long replyId) {
        TopicReplyEntity reply = requireLiveReply(replyId);
        requireSectionVisible(userId, requireLiveTopic(reply.getTopicId()).getSectionId());
        LikeResp resp = toggleLike(userId, LikeEntity.TYPE_TOPIC_REPLY, replyId);
        if (resp.liked() && reply.getUserId() != userId) {
            notify(reply.getUserId(), NotificationService.TYPE_LIKE,
                    nicknameOf(userId) + " 赞了你的回复", "/topics/" + reply.getTopicId());
        }
        return resp;
    }

    // ---- 表情反应与采纳 ----

    public ReactionService.ReactionState toggleTopicReaction(long userId, long topicId, String emoji) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        requireSectionVisible(userId, topic.getSectionId());
        return reactionService.toggle(userId, ReactionService.TARGET_TOPIC, topicId, emoji);
    }

    public ReactionService.ReactionState toggleReplyReaction(long userId, long replyId, String emoji) {
        TopicReplyEntity reply = requireLiveReply(replyId);
        requireSectionVisible(userId, requireLiveTopic(reply.getTopicId()).getSectionId());
        return reactionService.toggle(userId, ReactionService.TARGET_TOPIC_REPLY, replyId, emoji);
    }

    /** 当前主题采纳的回复 id，未采纳返回 null */
    public Long solutionReplyOf(long topicId) {
        TopicSolutionEntity solution = solutionMapper.selectById(topicId);
        return solution == null ? null : solution.getReplyId();
    }

    private long requireSolutionReply(long topicId) {
        TopicSolutionEntity solution = solutionMapper.selectById(topicId);
        return solution == null ? 0L : solution.getReplyId();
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
        long count = likeCountOf(type, targetId);
        return new LikeResp(liked, count);
    }

    public BookmarkResp toggleBookmark(long userId, long topicId) {
        ForumTopicEntity topic = requireLiveTopic(topicId);
        requireSectionVisible(userId, topic.getSectionId());
        LambdaQueryWrapper<BookmarkEntity> where = new LambdaQueryWrapper<BookmarkEntity>()
                .eq(BookmarkEntity::getUserId, userId)
                .eq(BookmarkEntity::getTargetType, BOOKMARK_TOPIC)
                .eq(BookmarkEntity::getTargetId, topicId);
        boolean bookmarked;
        if (bookmarkMapper.selectCount(where) > 0) {
            bookmarkMapper.delete(where);
            bookmarked = false;
        } else {
            BookmarkEntity mark = new BookmarkEntity();
            mark.setUserId(userId);
            mark.setTargetType(BOOKMARK_TOPIC);
            mark.setTargetId(topicId);
            mark.setCreatedAt(LocalDateTime.now());
            bookmarkMapper.insert(mark);
            bookmarked = true;
        }
        return new BookmarkResp(bookmarked);
    }

    /** 我的收藏列表，已删除的主题自动跳过 */
    public List<TopicSummary> listBookmarks(long userId, long cursor) {
        List<BookmarkEntity> marks = bookmarkMapper.selectList(
                new LambdaQueryWrapper<BookmarkEntity>()
                        .eq(BookmarkEntity::getUserId, userId)
                        .eq(BookmarkEntity::getTargetType, BOOKMARK_TOPIC)
                        .lt(cursor > 0, BookmarkEntity::getId, cursor)
                        .orderByDesc(BookmarkEntity::getId)
                        .last("LIMIT " + props.page()));
        if (marks.isEmpty()) {
            return List.of();
        }
        Map<Long, ForumTopicEntity> topicMap = new HashMap<>();
        for (BookmarkEntity mark : marks) {
            ForumTopicEntity topic = topicMapper.selectById(mark.getTargetId());
            if (topic != null && topic.getStatus() == 0) {
                topicMap.put(mark.getTargetId(), topic);
            }
        }
        List<ForumTopicEntity> ordered = marks.stream()
                .map(m -> topicMap.get(m.getTargetId()))
                .filter(Objects::nonNull)
                .toList();
        return assembleSummaries(ordered, userId, Map.of());
    }

    // ---- 编辑历史 ----

    public List<RevisionView> listTopicRevisions(long topicId) {
        requireLiveTopic(topicId);
        return listRevisions(REV_TARGET_TOPIC, topicId);
    }

    public List<RevisionView> listReplyRevisions(long replyId) {
        requireLiveReply(replyId);
        return listRevisions(REV_TARGET_REPLY, replyId);
    }

    private List<RevisionView> listRevisions(int targetType, long targetId) {
        List<ContentRevisionEntity> rows = revisionMapper.selectList(
                new LambdaQueryWrapper<ContentRevisionEntity>()
                        .eq(ContentRevisionEntity::getTargetType, targetType)
                        .eq(ContentRevisionEntity::getTargetId, targetId)
                        .orderByDesc(ContentRevisionEntity::getId));
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, UserEntity> editors = loadUsers(rows.stream()
                .map(ContentRevisionEntity::getEditorId).toList());
        return rows.stream().map(r -> {
            UserEntity editor = editors.get(r.getEditorId());
            return new RevisionView(r.getId(), r.getTargetType(), r.getTargetId(), r.getEditorId(),
                    editor == null ? null : editor.getUsername(),
                    r.getOldTitle(), r.getOldContent(), r.getReason(), ts(r.getCreatedAt()));
        }).toList();
    }

    private void saveRevision(int targetType, long targetId, long editorId,
                              String oldTitle, String oldContent, String reason) {
        ContentRevisionEntity rev = new ContentRevisionEntity();
        rev.setTargetType(targetType);
        rev.setTargetId(targetId);
        rev.setEditorId(editorId);
        rev.setOldTitle(oldTitle);
        rev.setOldContent(oldContent);
        rev.setReason(StringUtils.hasText(reason) ? reason.strip() : null);
        rev.setCreatedAt(LocalDateTime.now());
        revisionMapper.insert(rev);
        trimRevisions(targetType, targetId);
    }

    /** 每个目标只保留最近 N 条快照，超出删最旧 */
    private void trimRevisions(int targetType, long targetId) {
        int keep = props.keepRevisions();
        List<Long> ids = revisionMapper.selectList(new LambdaQueryWrapper<ContentRevisionEntity>()
                        .eq(ContentRevisionEntity::getTargetType, targetType)
                        .eq(ContentRevisionEntity::getTargetId, targetId)
                        .orderByAsc(ContentRevisionEntity::getId))
                .stream().map(ContentRevisionEntity::getId).toList();
        if (ids.size() > keep) {
            revisionMapper.deleteByIds(ids.subList(0, ids.size() - keep));
        }
    }

    // ---- 内部 ----

    private List<TopicSummary> assembleSummaries(List<ForumTopicEntity> topics,
                                                 long viewerId, Map<Long, Long> scores) {
        if (topics.isEmpty()) {
            return List.of();
        }
        Map<Long, UserEntity> users = loadUsers(topics.stream()
                .map(ForumTopicEntity::getUserId).toList());
        Map<Long, List<String>> tagNames = loadTagNames(topics.stream()
                .map(ForumTopicEntity::getId).toList());
        Map<Long, Long> likes = likeCounts(LikeEntity.TYPE_TOPIC, topics.stream()
                .map(ForumTopicEntity::getId).toList());
        Map<Long, ReactionService.ReactionState> reactions = reactionService.batch(
                ReactionService.TARGET_TOPIC, topics.stream()
                        .map(ForumTopicEntity::getId).toList(), viewerId);
        Map<Long, Long> solvedTopics = solutionMapper.selectList(
                        new LambdaQueryWrapper<TopicSolutionEntity>()
                                .in(TopicSolutionEntity::getTopicId, topics.stream()
                                        .map(ForumTopicEntity::getId).toList()))
                .stream()
                .collect(Collectors.toMap(TopicSolutionEntity::getTopicId,
                        TopicSolutionEntity::getReplyId));
        return topics.stream().map(t -> new TopicSummary(
                t.getId(), t.getSectionId(), t.getUserId(),
                usernameOf(users.get(t.getUserId())), nicknameOf(users.get(t.getUserId())),
                t.getTitle(), tagNames.getOrDefault(t.getId(), List.of()),
                t.getIsPinned() != null && t.getIsPinned() == 1,
                t.getIsLocked() != null && t.getIsLocked() == 1,
                t.getReplyCount() == null ? 0 : t.getReplyCount(),
                likes.getOrDefault(t.getId(), 0L),
                reactions.getOrDefault(t.getId(), new ReactionService.ReactionState(Map.of(), null)).reactions(),
                reactions.getOrDefault(t.getId(), new ReactionService.ReactionState(Map.of(), null)).mine(),
                t.getViewCount() == null ? 0 : t.getViewCount(),
                scores.getOrDefault(t.getId(), 0L),
                solvedTopics.containsKey(t.getId()),
                ts(t.getLastReplyAt()), ts(t.getCreatedAt()))).toList();
    }

    private TopicDetail toTopicDetail(ForumTopicEntity topic, UserEntity author, long viewerId) {
        List<String> tags = loadTagNames(List.of(topic.getId()))
                .getOrDefault(topic.getId(), List.of());
        ReactionService.ReactionState reaction = reactionService.batch(
                ReactionService.TARGET_TOPIC, List.of(topic.getId()), viewerId)
                .getOrDefault(topic.getId(), new ReactionService.ReactionState(Map.of(), null));
        return new TopicDetail(topic.getId(), topic.getSectionId(), topic.getUserId(),
                usernameOf(author), nicknameOf(author), topic.getTitle(), topic.getContentMd(),
                tags, topic.getIsPinned() != null && topic.getIsPinned() == 1,
                topic.getIsLocked() != null && topic.getIsLocked() == 1,
                topic.getReplyCount() == null ? 0 : topic.getReplyCount(),
                likeCountOf(LikeEntity.TYPE_TOPIC, topic.getId()),
                reaction.reactions(), reaction.mine(),
                topic.getViewCount() == null ? 0 : topic.getViewCount(),
                solutionReplyOf(topic.getId()),
                ts(topic.getLastReplyAt()), ts(topic.getCreatedAt()), ts(topic.getUpdatedAt()));
    }

    private ReplyView toReplyView(TopicReplyEntity reply, UserEntity author, long likeCount,
                                  Map<String, Long> reactions, String myReaction, boolean accepted) {
        return new ReplyView(reply.getId(), reply.getTopicId(), reply.getUserId(),
                usernameOf(author), nicknameOf(author), reply.getReplyToId(),
                reply.getFloorNo() == null ? 0 : reply.getFloorNo(),
                reply.getContentMd(), likeCount, reactions, myReaction, accepted,
                ts(reply.getCreatedAt()));
    }

    private void applyTags(long topicId, List<String> names) {
        if (names.isEmpty()) {
            return;
        }
        for (String name : names) {
            TagEntity tag = tagMapper.selectOne(new LambdaQueryWrapper<TagEntity>()
                    .eq(TagEntity::getName, name));
            if (tag == null) {
                tag = new TagEntity();
                tag.setName(name);
                tag.setCreatedAt(LocalDateTime.now());
                try {
                    tagMapper.insert(tag);
                } catch (DuplicateKeyException e) {
                    // 并发建同名标签时回退为复用已有行
                    tag = tagMapper.selectOne(new LambdaQueryWrapper<TagEntity>()
                            .eq(TagEntity::getName, name));
                }
            }
            if (tag == null) {
                continue;
            }
            TopicTagEntity link = new TopicTagEntity();
            link.setTopicId(topicId);
            link.setTagId(tag.getId());
            topicTagMapper.insert(link);
        }
    }

    private List<String> normalizeTags(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (String item : raw) {
            String name = item == null ? "" : item.strip();
            if (name.isEmpty()) {
                continue;
            }
            if (name.length() > props.tagMax() || names.size() >= props.tagsLimit()) {
                throw new BizException(ErrorCode.TAG_LIMIT,
                        "标签最多 " + props.tagsLimit() + " 个，单个不超过 " + props.tagMax() + " 字");
            }
            names.add(name);
        }
        return List.copyOf(names);
    }

    private ForumTopicEntity requireLiveTopic(long topicId) {
        ForumTopicEntity topic = topicMapper.selectById(topicId);
        if (topic == null || topic.getStatus() != 0) {
            throw new BizException(ErrorCode.TOPIC_NOT_FOUND);
        }
        return topic;
    }

    private TopicReplyEntity requireLiveReply(long replyId) {
        TopicReplyEntity reply = replyMapper.selectById(replyId);
        if (reply == null || reply.getStatus() != 0) {
            throw new BizException(ErrorCode.REPLY_NOT_FOUND);
        }
        return reply;
    }

    private String requireText(String raw, int max, String message) {
        String text = raw == null ? "" : raw.strip();
        if (text.isEmpty() || text.length() > max) {
            throw new BizException(ErrorCode.PARAM_INVALID, message);
        }
        return text;
    }

    private Map<Long, UserEntity> loadUsers(Collection<Long> userIds) {
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(UserEntity::getId, Function.identity()));
    }

    private Map<Long, List<String>> loadTagNames(List<Long> topicIds) {
        List<TopicTagEntity> links = topicTagMapper.selectList(
                new LambdaQueryWrapper<TopicTagEntity>()
                        .in(TopicTagEntity::getTopicId, topicIds));
        if (links.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> tagNames = tagMapper.selectBatchIds(links.stream()
                        .map(TopicTagEntity::getTagId).distinct().toList()).stream()
                .collect(Collectors.toMap(TagEntity::getId, TagEntity::getName));
        Map<Long, List<String>> result = new HashMap<>();
        for (TopicTagEntity link : links) {
            String name = tagNames.get(link.getTagId());
            if (name != null) {
                result.computeIfAbsent(link.getTopicId(), k -> new ArrayList<>()).add(name);
            }
        }
        return result;
    }

    private Map<Long, Long> likeCounts(int type, List<Long> targetIds) {
        if (targetIds.isEmpty()) {
            return Map.of();
        }
        return likeMapper.selectList(new LambdaQueryWrapper<LikeEntity>()
                        .eq(LikeEntity::getTargetType, type)
                        .in(LikeEntity::getTargetId, targetIds))
                .stream()
                .collect(Collectors.groupingBy(LikeEntity::getTargetId, Collectors.counting()));
    }

    private long likeCountOf(int type, long targetId) {
        return likeMapper.selectCount(new LambdaQueryWrapper<LikeEntity>()
                .eq(LikeEntity::getTargetType, type)
                .eq(LikeEntity::getTargetId, targetId));
    }

    private String usernameOf(UserEntity user) {
        return user == null ? null : user.getUsername();
    }

    private String nicknameOf(UserEntity user) {
        return user == null ? null
                : (StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername());
    }

    private void notify(long recipientId, String type, String content, String link) {
        notificationService.create(recipientId, type, content, link);
    }

    private String nicknameOf(long userId) {
        return nicknameOf(userMapper.selectById(userId));
    }

    private String ts(LocalDateTime time) {
        return time == null ? null : time.toString();
    }
}
