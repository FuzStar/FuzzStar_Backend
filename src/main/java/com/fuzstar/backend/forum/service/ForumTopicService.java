package com.fuzstar.backend.forum.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.forum.mapper.ForumBoardMapper;
import com.fuzstar.backend.forum.mapper.ForumPollMapper;
import com.fuzstar.backend.forum.mapper.ForumPostMapper;
import com.fuzstar.backend.forum.mapper.ForumTopicMapper;
import com.fuzstar.backend.forum.model.ForumBoard;
import com.fuzstar.backend.forum.model.ForumBoardSubscription;
import com.fuzstar.backend.forum.model.ForumPoll;
import com.fuzstar.backend.forum.model.ForumPost;
import com.fuzstar.backend.forum.model.ForumTopic;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.gallery.mapper.AlbumMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Album;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.growth.service.GrowthAndPointsService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.ops.metrics.FuzzStarMetrics;
import com.fuzstar.backend.penalty.PenaltyGuardService;
import com.fuzstar.backend.social.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ForumTopicService {

    private static final Set<String> PIN_SCOPES = Set.of("NONE", "BOARD", "GLOBAL");
    private static final Set<String> EMBED_TYPES = Set.of("FURSONA", "FURSUIT", "CONVENTION", "ARTWORK", "ALBUM");

    private final ForumTopicMapper topicMapper;
    private final ForumPostMapper postMapper;
    private final ForumBoardMapper boardMapper;
    private final ForumPollMapper pollMapper;
    private final ForumBoardService boardService;
    private final ForumTrustLevelService trustLevelService;
    private final DynamicConfigService configService;
    private final PenaltyGuardService penaltyGuard;
    private final JsonMapper jsonMapper;
    @Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;
    @Autowired(required = false)
    private GrowthAndPointsService growthService;
    @Autowired(required = false)
    private NotificationService notificationService;
    private final AuditLogService auditLogService;
    @Autowired(required = false)
    private FuzzStarMetrics metrics;
    @Autowired(required = false)
    private FursonaMapper fursonaMapper;
    @Autowired(required = false)
    private FursuitMapper fursuitMapper;
    @Autowired(required = false)
    private ConventionMapper conventionMapper;
    @Autowired(required = false)
    private ArtworkMapper artworkMapper;
    @Autowired(required = false)
    private AlbumMapper albumMapper;

    public void setEmbedMappers(FursonaMapper fursonaMapper,
                                FursuitMapper fursuitMapper,
                                ConventionMapper conventionMapper,
                                ArtworkMapper artworkMapper,
                                AlbumMapper albumMapper) {
        this.fursonaMapper = fursonaMapper;
        this.fursuitMapper = fursuitMapper;
        this.conventionMapper = conventionMapper;
        this.artworkMapper = artworkMapper;
        this.albumMapper = albumMapper;
    }

    public ForumTopicService(ForumTopicMapper topicMapper,
                             ForumPostMapper postMapper,
                             ForumBoardMapper boardMapper,
                             ForumPollMapper pollMapper,
                             ForumBoardService boardService,
                             ForumTrustLevelService trustLevelService,
                             DynamicConfigService configService,
                             PenaltyGuardService penaltyGuard,
                             JsonMapper jsonMapper,
                             AuditLogService auditLogService) {
        this.topicMapper = topicMapper;
        this.postMapper = postMapper;
        this.boardMapper = boardMapper;
        this.pollMapper = pollMapper;
        this.boardService = boardService;
        this.trustLevelService = trustLevelService;
        this.configService = configService;
        this.penaltyGuard = penaltyGuard;
        this.jsonMapper = jsonMapper;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public Map<String, Object> createTopic(Long boardId, Long authorUserId, String title, String prefix,
                                           String contentMd, List<String> tags, List<Map<String, Object>> embeddedRefs,
                                           boolean anonymous, boolean isWiki,
                                           String pollQuestion, List<String> pollOptions,
                                           boolean pollMultiple, OffsetDateTime pollClosesAt) {
        return createTopic(boardId, authorUserId, title, prefix, contentMd,
                ForumRichTextSanitizer.FORMAT_MARKDOWN, tags, embeddedRefs, anonymous, isWiki,
                pollQuestion, pollOptions, pollMultiple, pollClosesAt);
    }

    @Transactional
    public Map<String, Object> createTopic(Long boardId, Long authorUserId, String title, String prefix,
                                           String content, String contentFormat,
                                           List<String> tags, List<Map<String, Object>> embeddedRefs,
                                           boolean anonymous, boolean isWiki,
                                           String pollQuestion, List<String> pollOptions,
                                           boolean pollMultiple, OffsetDateTime pollClosesAt) {
        boardService.assertForumEnabled();
        penaltyGuard.assertNotMuted(authorUserId);
        ForumBoard board = boardService.requireBoard(boardId);
        if (Boolean.TRUE.equals(board.getIsArchived())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Board is archived");
        }
        trustLevelService.assertTrustLevel(authorUserId,
                board.getMinTrustLevel() == null ? 0 : board.getMinTrustLevel(), "posting in this board");

        int maxTitle = configService.getInt("forum.topic.title_max_length");
        String cleanTitle = cleanAndCheck(title, maxTitle, "title");
        int maxContent = configService.getInt("forum.post.content_max_length");
        ForumRichTextSanitizer.SanitizedContent sanitized = sanitizePostContent(authorUserId, content, contentFormat, maxContent);
        String cleanContent = sanitized.rawStored();

        String cleanPrefix = prefix == null ? "" : prefix.trim();
        if (!cleanPrefix.isEmpty() && board.getPrefixes() != null && !board.getPrefixes().isEmpty()
                && !board.getPrefixes().contains(cleanPrefix)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported prefix for this board");
        }
        if (anonymous && !Boolean.TRUE.equals(board.getAllowAnonymous())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Anonymous posting is disabled in this board");
        }
        if (isWiki && !Boolean.TRUE.equals(board.getAllowWiki())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Wiki topics are disabled in this board");
        }
        String refsJson = validateAndSerializeEmbeds(embeddedRefs, authorUserId);
        String alias = anonymous ? buildAnonymousAlias(authorUserId) : "";
        OffsetDateTime now = OffsetDateTime.now();

        ForumTopic topic = new ForumTopic();
        topic.setBoardId(boardId);
        topic.setAuthorUserId(authorUserId);
        topic.setIsAnonymous(anonymous);
        topic.setAnonymousAlias(alias);
        topic.setTitle(cleanTitle);
        topic.setPrefix(cleanPrefix);
        topic.setTags(tags == null ? List.of() : tags.stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().limit(8).toList());
        topic.setEmbeddedRefsJson(refsJson);
        topic.setIsPinned(false);
        topic.setPinScope("NONE");
        topic.setIsEssence(false);
        topic.setIsLocked(false);
        topic.setIsSunk(false);
        topic.setIsWiki(isWiki);
        topic.setSlowModeSeconds(board.getDefaultSlowModeSeconds() == null ? 0 : board.getDefaultSlowModeSeconds());
        topic.setModerationStatus("APPROVED");
        topic.setViewCount(0L);
        topic.setReplyCount(0);
        topic.setLikeCount(0);
        topic.setLastPostNumber(1);
        topic.setLastRepliedAt(now);
        topic.setLastRepliedBy(authorUserId);
        topic.setCreatedAt(now);
        topic.setUpdatedAt(now);
        topicMapper.insert(topic);

        ForumPost opPost = new ForumPost();
        opPost.setTopicId(topic.getId());
        opPost.setPostNumber(1);
        opPost.setAuthorUserId(authorUserId);
        opPost.setIsAnonymous(anonymous);
        opPost.setAnonymousAlias(alias);
        opPost.setContentFormat(sanitized.format());
        opPost.setContentMd(sanitized.rawStored());
        opPost.setContentHtml(sanitized.safeHtml());
        opPost.setQuoteExcerpt("");
        opPost.setLikeCount(0);
        opPost.setIsWikiEditable(isWiki);
        opPost.setModerationStatus("APPROVED");
        opPost.setEditCount(0);
        opPost.setCreatedAt(now);
        opPost.setUpdatedAt(now);
        postMapper.insert(opPost);

        ForumPoll poll = null;
        if (pollQuestion != null && !pollQuestion.isBlank()) {
            if (!Boolean.TRUE.equals(board.getAllowPolls())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Polls are disabled in this board");
            }
            List<String> cleanOpts = pollOptions == null ? List.of()
                    : pollOptions.stream().filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).toList();
            if (cleanOpts.size() < 2 || cleanOpts.size() > 10) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Poll must have between 2 and 10 options");
            }
            poll = new ForumPoll();
            poll.setTopicId(topic.getId());
            poll.setQuestion(cleanAndCheck(pollQuestion, 200, "pollQuestion"));
            poll.setOptionsJson(toJson(cleanOpts));
            poll.setMultipleChoice(pollMultiple);
            poll.setClosesAt(pollClosesAt);
            poll.setCreatedAt(now);
            pollMapper.insert(poll);
            topic.setPollId(poll.getId());
            topicMapper.updateById(topic);
        }

        boardMapper.update(null, new UpdateWrapper<ForumBoard>()
                .eq("id", boardId)
                .setSql("topic_count = topic_count + 1, post_count = post_count + 1")
                .set("updated_at", now));
        trustLevelService.recordActivity(authorUserId, 1, 0, 1, 0);
        if (metrics != null) metrics.incrementForumTopicsCreated();

        if (growthService != null) {
            long xp = Math.max(0L, configService.getLong("forum.reward.topic_created_xp"));
            long pts = Math.max(0L, configService.getLong("forum.reward.topic_created_points"));
            growthService.awardAction(authorUserId, "FORUM_TOPIC_CREATED", xp, pts,
                    "FORUM_TOPIC", String.valueOf(topic.getId()), cleanTitle);
        }
        if (notificationService != null) {
            for (ForumBoardSubscription watcher : boardService.listBoardWatchers(boardId)) {
                if (!Objects.equals(watcher.getUserId(), authorUserId)) {
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("boardId", boardId);
                    payload.put("title", cleanTitle);
                    notificationService.notifyUser(watcher.getUserId(), anonymous ? null : authorUserId,
                            "FORUM_NEW_TOPIC", "FORUM_TOPIC", topic.getId(), payload);
                }
            }
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("topic", maskTopic(topic));
        res.put("firstPost", maskPost(opPost));
        res.put("poll", poll);
        return res;
    }

    public List<Map<String, Object>> listTopics(Long boardId, String sort, String prefix, String tag,
                                                String keyword, int limit, int offset) {
        boardService.assertForumEnabled();
        int safeLimit = Math.min(100, Math.max(1, limit));
        int safeOffset = Math.max(0, offset);
        LambdaQueryWrapper<ForumTopic> q = new LambdaQueryWrapper<ForumTopic>()
                .isNull(ForumTopic::getDeletedAt)
                .eq(ForumTopic::getModerationStatus, "APPROVED");
        if (boardId != null) {
            q.eq(ForumTopic::getBoardId, boardId);
        }
        if (prefix != null && !prefix.isBlank()) {
            q.eq(ForumTopic::getPrefix, prefix.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            q.like(ForumTopic::getTitle, keyword.trim());
        }
        if (tag != null && !tag.isBlank()) {
            q.apply("{0} = ANY(tags)", tag.trim());
        }
        String mode = sort == null ? "BUMP" : sort.trim().toUpperCase(Locale.ROOT);
        switch (mode) {
            case "LATEST" -> q.orderByDesc(ForumTopic::getCreatedAt).orderByDesc(ForumTopic::getId);
            case "ESSENCE" -> q.eq(ForumTopic::getIsEssence, true).orderByDesc(ForumTopic::getLastRepliedAt);
            case "MOST_REPLIED" -> q.orderByDesc(ForumTopic::getReplyCount).orderByDesc(ForumTopic::getViewCount);
            case "HOT" -> {
                int days = Math.max(1, configService.getInt("forum.hot.window_days"));
                q.ge(ForumTopic::getLastRepliedAt, OffsetDateTime.now().minusDays(days))
                        .orderByDesc(ForumTopic::getReplyCount)
                        .orderByDesc(ForumTopic::getLikeCount)
                        .orderByDesc(ForumTopic::getViewCount);
            }
            default -> q.orderByDesc(ForumTopic::getIsPinned)
                    .orderByAsc(ForumTopic::getIsSunk)
                    .orderByDesc(ForumTopic::getLastRepliedAt)
                    .orderByDesc(ForumTopic::getId);
        }
        q.last("LIMIT " + safeLimit + " OFFSET " + safeOffset);
        return topicMapper.selectList(q).stream().map(ForumTopicService::maskTopic).toList();
    }

    public Map<String, Object> getTopicDetail(Long topicId, Long viewerId, String viewerRole) {
        boardService.assertForumEnabled();
        ForumTopic topic = requireVisibleTopic(topicId, viewerId, viewerRole);
        topicMapper.update(null, new UpdateWrapper<ForumTopic>()
                .eq("id", topicId)
                .setSql("view_count = view_count + 1"));
        topic.setViewCount((topic.getViewCount() == null ? 0L : topic.getViewCount()) + 1L);
        ForumPoll poll = topic.getPollId() == null ? null : pollMapper.selectById(topic.getPollId());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("topic", maskTopic(topic));
        res.put("poll", poll);
        return res;
    }

    public ForumTopic requireVisibleTopic(Long topicId, Long viewerId, String viewerRole) {
        ForumTopic topic = topicId == null ? null : topicMapper.selectById(topicId);
        if (topic == null || topic.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum topic not found");
        }
        if (!"APPROVED".equalsIgnoreCase(topic.getModerationStatus())
                && !boardService.canModerateBoard(viewerId, viewerRole, topic.getBoardId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Forum topic not found");
        }
        return topic;
    }

    @Transactional
    public ForumTopic pinTopic(Long topicId, String pinScope, Long operatorId, String operatorRole) {
        ForumTopic topic = requireVisibleTopic(topicId, operatorId, operatorRole);
        String scope = pinScope == null ? "NONE" : pinScope.trim().toUpperCase(Locale.ROOT);
        if (!PIN_SCOPES.contains(scope)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid pinScope");
        }
        if ("GLOBAL".equals(scope) && !"ADMIN".equalsIgnoreCase(operatorRole) && !"MODERATOR".equalsIgnoreCase(operatorRole)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Global pin requires ADMIN or MODERATOR role");
        }
        boardService.assertCanModerateBoard(operatorId, operatorRole, topic.getBoardId());
        topic.setPinScope(scope);
        topic.setIsPinned(!"NONE".equals(scope));
        topic.setUpdatedAt(OffsetDateTime.now());
        topicMapper.updateById(topic);
        audit("FORUM_TOPIC_PINNED", operatorId, topicId, Map.of("pinScope", scope));
        return topic;
    }

    @Transactional
    public ForumTopic setEssence(Long topicId, boolean essence, Long operatorId, String operatorRole) {
        ForumTopic topic = requireVisibleTopic(topicId, operatorId, operatorRole);
        boardService.assertCanModerateBoard(operatorId, operatorRole, topic.getBoardId());
        topic.setIsEssence(essence);
        topic.setUpdatedAt(OffsetDateTime.now());
        topicMapper.updateById(topic);
        audit("FORUM_TOPIC_ESSENCE", operatorId, topicId, Map.of("essence", essence));
        return topic;
    }

    @Transactional
    public ForumTopic setLocked(Long topicId, boolean locked, Long operatorId, String operatorRole) {
        ForumTopic topic = requireVisibleTopic(topicId, operatorId, operatorRole);
        boardService.assertCanModerateBoard(operatorId, operatorRole, topic.getBoardId());
        topic.setIsLocked(locked);
        topic.setUpdatedAt(OffsetDateTime.now());
        topicMapper.updateById(topic);
        audit("FORUM_TOPIC_LOCKED", operatorId, topicId, Map.of("locked", locked));
        return topic;
    }

    @Transactional
    public ForumTopic setSunk(Long topicId, boolean sunk, Long operatorId, String operatorRole) {
        ForumTopic topic = requireVisibleTopic(topicId, operatorId, operatorRole);
        boardService.assertCanModerateBoard(operatorId, operatorRole, topic.getBoardId());
        topic.setIsSunk(sunk);
        topic.setUpdatedAt(OffsetDateTime.now());
        topicMapper.updateById(topic);
        audit("FORUM_TOPIC_SUNK", operatorId, topicId, Map.of("sunk", sunk));
        return topic;
    }

    @Transactional
    public ForumTopic setSlowMode(Long topicId, int seconds, Long operatorId, String operatorRole) {
        ForumTopic topic = requireVisibleTopic(topicId, operatorId, operatorRole);
        boardService.assertCanModerateBoard(operatorId, operatorRole, topic.getBoardId());
        int maxSlow = Math.max(0, configService.getInt("forum.slow_mode.max_seconds"));
        if (seconds < 0 || seconds > maxSlow) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "slowModeSeconds out of range");
        }
        topic.setSlowModeSeconds(seconds);
        topic.setUpdatedAt(OffsetDateTime.now());
        topicMapper.updateById(topic);
        audit("FORUM_TOPIC_SLOW_MODE", operatorId, topicId, Map.of("seconds", seconds));
        return topic;
    }

    @Transactional
    public ForumTopic setWiki(Long topicId, boolean wiki, Long operatorId, String operatorRole) {
        ForumTopic topic = requireVisibleTopic(topicId, operatorId, operatorRole);
        boardService.assertCanModerateBoard(operatorId, operatorRole, topic.getBoardId());
        topic.setIsWiki(wiki);
        topic.setUpdatedAt(OffsetDateTime.now());
        topicMapper.updateById(topic);
        postMapper.update(null, new UpdateWrapper<ForumPost>()
                .eq("topic_id", topicId)
                .eq("post_number", 1)
                .set("is_wiki_editable", wiki));
        audit("FORUM_TOPIC_WIKI", operatorId, topicId, Map.of("wiki", wiki));
        return topic;
    }

    @Transactional
    public ForumTopic moveTopic(Long topicId, Long targetBoardId, Long operatorId, String operatorRole) {
        ForumTopic topic = requireVisibleTopic(topicId, operatorId, operatorRole);
        return ForumTopicModerationOps.moveTopic(
                topic, targetBoardId, operatorId, operatorRole,
                boardService, topicMapper, boardMapper, auditLogService);
    }

    @Transactional
    public ForumTopic markSolved(Long topicId, Long postId, Long actorId, String actorRole) {
        ForumTopic topic = requireVisibleTopic(topicId, actorId, actorRole);
        ForumBoard board = boardService.requireBoard(topic.getBoardId());
        if (!Boolean.TRUE.equals(board.getAllowSolved())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Solved answers are disabled in this board");
        }
        boolean allowed = Objects.equals(topic.getAuthorUserId(), actorId)
                || boardService.canModerateBoard(actorId, actorRole, topic.getBoardId());
        if (!allowed) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the topic author or board moderator can mark solved");
        }
        ForumPost answer = postMapper.selectById(postId);
        if (answer == null || answer.getDeletedAt() != null || !Objects.equals(answer.getTopicId(), topicId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Answer post not found in this topic");
        }
        boolean newlySolved = topic.getSolvedPostId() == null;
        topic.setSolvedPostId(postId);
        topic.setUpdatedAt(OffsetDateTime.now());
        topicMapper.updateById(topic);

        if (newlySolved && !Objects.equals(answer.getAuthorUserId(), topic.getAuthorUserId()) && growthService != null) {
            long xp = Math.max(0L, configService.getLong("forum.reward.solved_xp"));
            long pts = Math.max(0L, configService.getLong("forum.reward.solved_points"));
            growthService.awardAction(answer.getAuthorUserId(), "FORUM_ANSWER_SOLVED", xp, pts,
                    "FORUM_POST", String.valueOf(postId), topic.getTitle());
        }
        if (notificationService != null && !Objects.equals(answer.getAuthorUserId(), actorId)) {
            notificationService.notifyUser(answer.getAuthorUserId(), actorId, "FORUM_SOLVED",
                    "FORUM_TOPIC", topicId, Map.of("postId", postId, "title", topic.getTitle()));
        }
        audit("FORUM_TOPIC_SOLVED", actorId, topicId, Map.of("postId", postId));
        return topic;
    }

    @Transactional
    public Map<String, Object> mergeTopics(Long sourceTopicId, Long targetTopicId, Long operatorId, String operatorRole) {
        return ForumTopicModerationOps.mergeTopics(
                sourceTopicId, targetTopicId, operatorId, operatorRole,
                this, boardService, topicMapper, postMapper, boardMapper, auditLogService);
    }

    @Transactional
    public Map<String, Object> splitTopic(Long sourceTopicId, List<Long> postIds, Long targetBoardId,
                                          String newTitle, Long operatorId, String operatorRole) {
        return ForumTopicModerationOps.splitTopic(
                sourceTopicId, postIds, targetBoardId, newTitle, operatorId, operatorRole,
                this, boardService, topicMapper, postMapper, boardMapper, configService, auditLogService);
    }

    public Map<String, Object> revealAnonymousAuthor(String targetType, Long targetId, Long adminId) {
        String type = targetType == null ? "" : targetType.trim().toUpperCase(Locale.ROOT);
        Long realAuthorId;
        String alias;
        if ("TOPIC".equals(type)) {
            ForumTopic t = topicMapper.selectById(targetId);
            if (t == null) throw new BusinessException(ErrorCode.NOT_FOUND, "Topic not found");
            realAuthorId = t.getAuthorUserId();
            alias = t.getAnonymousAlias();
        } else if ("POST".equals(type)) {
            ForumPost p = postMapper.selectById(targetId);
            if (p == null) throw new BusinessException(ErrorCode.NOT_FOUND, "Post not found");
            realAuthorId = p.getAuthorUserId();
            alias = p.getAnonymousAlias();
        } else {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetType must be TOPIC or POST");
        }
        audit("FORUM_ANONYMOUS_REVEAL", adminId, targetId, Map.of("targetType", type, "realAuthorId", realAuthorId));
        if (metrics != null) metrics.incrementForumAnonymousRevealed();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("targetType", type);
        res.put("targetId", targetId);
        res.put("anonymousAlias", alias);
        res.put("realAuthorUserId", realAuthorId);
        return res;
    }

    public String buildRssXml(String boardSlug) {
        boardService.assertForumEnabled();
        Long boardId = null;
        String title = "FuzzStar Forum";
        if (boardSlug != null && !boardSlug.isBlank()) {
            ForumBoard b = boardService.getBoardBySlug(boardSlug);
            boardId = b.getId();
            title = "FuzzStar Forum - " + b.getName();
        }
        return ForumTopicPresenter.renderRssXml(title, listTopics(boardId, "LATEST", null, null, null, 30, 0));
    }

    public static Map<String, Object> maskTopic(ForumTopic t) {
        return ForumTopicPresenter.maskTopic(t);
    }

    public static Map<String, Object> maskPost(ForumPost p) {
        return ForumTopicPresenter.maskPost(p);
    }

    private String validateAndSerializeEmbeds(List<Map<String, Object>> refs, Long authorUserId) {
        return ForumTopicEmbedValidator.validateAndSerialize(
                refs, authorUserId, jsonMapper,
                fursonaMapper, fursuitMapper, conventionMapper, artworkMapper, albumMapper);
    }

    String buildAnonymousAlias(Long userId) {
        String prefix = configService.getString("forum.anonymous.alias_prefix");
        String hash = HashUtils.sha256Hex("fs-anon:" + userId).substring(0, 6).toUpperCase(Locale.ROOT);
        return prefix + hash;
    }

    String cleanAndCheck(String input, int maxLen, String field) {
        String raw = input == null ? "" : input;
        String cleaned = (safety != null ? safety.sanitizePlainText(raw) : raw).trim();
        if (cleaned.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " is required");
        }
        if (cleaned.length() > maxLen) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " exceeds maximum length");
        }
        if (safety != null) {
            ContentSafetyGateway.SafetyCheckResult check = safety.checkText(cleaned);
            if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
                throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
            }
        }
        return cleaned;
    }

    void assertLinkAllowed(Long userId, String content) {
        if (content != null && (content.contains("http://") || content.contains("https://"))) {
            int minTl = configService.getInt("forum.trust.link_min_level");
            trustLevelService.assertTrustLevel(userId, minTl, "posting external links");
        }
    }

    ForumRichTextSanitizer.SanitizedContent sanitizePostContent(Long userId, String rawContent,
                                                                String requestedFormat, int maxLen) {
        String format = ForumRichTextSanitizer.normalizeFormat(requestedFormat);
        if (ForumRichTextSanitizer.FORMAT_HTML.equals(format)) {
            if (!configService.getBoolean("forum.rich_text.enabled")) {
                throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Rich-text HTML posts are currently disabled");
            }
            List<String> allowedHosts = configService.getCsvList("forum.rich_text.allowed_image_hosts");
            ForumRichTextSanitizer.SanitizedContent result =
                    ForumRichTextSanitizer.sanitizeHtml(rawContent, maxLen, allowedHosts);
            if (safety != null && !result.plainText().isBlank()) {
                ContentSafetyGateway.SafetyCheckResult check = safety.checkText(result.plainText());
                if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
                    throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
                }
            }
            if (result.containsExternalLink()) {
                int minTl = configService.getInt("forum.trust.link_min_level");
                trustLevelService.assertTrustLevel(userId, minTl, "posting external links");
            }
            return result;
        }
        String cleaned = cleanAndCheck(rawContent, maxLen, "contentMd");
        assertLinkAllowed(userId, cleaned);
        List<String> allowedHosts = configService.getCsvList("forum.rich_text.allowed_image_hosts");
        return ForumRichTextSanitizer.renderMarkdownToSafeHtml(cleaned, maxLen, allowedHosts);
    }

    private String toJson(Object value) {
        try {
            return jsonMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "[]";
        }
    }

    private void audit(String action, Long operatorId, Long targetId, Map<String, Object> detail) {
        if (auditLogService != null) {
            auditLogService.record(operatorId, action, "FORUM_TOPIC", targetId, detail, null);
        }
    }

    public static String escapeHtml(String s) {
        return ForumTopicPresenter.escapeHtml(s);
    }
}
