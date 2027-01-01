package com.fuzstar.backend.forum;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.forum.mapper.*;
import com.fuzstar.backend.forum.model.*;
import com.fuzstar.backend.forum.service.*;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.AlbumMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.penalty.PenaltyGuardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class V26ForumSuiteTest {

    private ForumBoardMapper boardMapper;
    private ForumBoardModeratorMapper modMapper;
    private ForumBoardSubscriptionMapper boardSubMapper;
    private ForumTopicMapper topicMapper;
    private ForumPostMapper postMapper;
    private ForumPostRevisionMapper revisionMapper;
    private ForumPostLikeMapper likeMapper;
    private ForumPostReactionMapper reactionMapper;
    private ForumTopicReadStateMapper readStateMapper;
    private ForumTopicSubscriptionMapper topicSubMapper;
    private ForumBookmarkMapper bookmarkMapper;
    private ForumDraftMapper draftMapper;
    private ForumPollMapper pollMapper;
    private ForumPollVoteMapper pollVoteMapper;
    private ForumUserTrustLevelMapper trustMapper;
    private FursonaMapper fursonaMapper;
    private FursuitMapper fursuitMapper;
    private ConventionMapper conventionMapper;
    private ArtworkMapper artworkMapper;
    private AlbumMapper albumMapper;
    private DynamicConfigService config;
    private PenaltyGuardService penaltyGuard;
    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;

    private ForumTrustLevelService trustService;
    private ForumBoardService boardService;
    private ForumTopicService topicService;
    private ForumPostService postService;
    private ForumEngagementService engagementService;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        boardMapper = mock(ForumBoardMapper.class);
        modMapper = mock(ForumBoardModeratorMapper.class);
        boardSubMapper = mock(ForumBoardSubscriptionMapper.class);
        topicMapper = mock(ForumTopicMapper.class);
        postMapper = mock(ForumPostMapper.class);
        revisionMapper = mock(ForumPostRevisionMapper.class);
        likeMapper = mock(ForumPostLikeMapper.class);
        reactionMapper = mock(ForumPostReactionMapper.class);
        readStateMapper = mock(ForumTopicReadStateMapper.class);
        topicSubMapper = mock(ForumTopicSubscriptionMapper.class);
        bookmarkMapper = mock(ForumBookmarkMapper.class);
        draftMapper = mock(ForumDraftMapper.class);
        pollMapper = mock(ForumPollMapper.class);
        pollVoteMapper = mock(ForumPollVoteMapper.class);
        trustMapper = mock(ForumUserTrustLevelMapper.class);
        config = mock(DynamicConfigService.class);
        penaltyGuard = mock(PenaltyGuardService.class);
        redis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);

        when(config.getBoolean("feature.forum.enabled")).thenReturn(true);
        when(config.getInt("forum.topic.title_max_length")).thenReturn(120);
        when(config.getInt("forum.post.content_max_length")).thenReturn(20000);
        when(config.getInt("forum.post.edit_window_minutes")).thenReturn(1440);
        when(config.getInt("forum.slow_mode.max_seconds")).thenReturn(86400);
        when(config.getInt("forum.drafts.max_per_user")).thenReturn(20);
        when(config.getInt("forum.bookmarks.max_per_user")).thenReturn(200);
        when(config.getInt("forum.hot.window_days")).thenReturn(7);
        when(config.getString("forum.anonymous.alias_prefix")).thenReturn("匿名小兽#");
        when(config.getCsvList("forum.reactions.allowed_codes")).thenReturn(List.of("PAW", "SPARKLE", "HEART"));
        when(config.getInt("forum.trust.tl1_min_posts_read")).thenReturn(10);
        when(config.getInt("forum.trust.tl1_min_posts_created")).thenReturn(2);
        when(config.getInt("forum.trust.tl2_min_posts_read")).thenReturn(50);
        when(config.getInt("forum.trust.tl2_min_likes_received")).thenReturn(5);
        when(config.getInt("forum.trust.tl3_min_posts_read")).thenReturn(200);
        when(config.getInt("forum.trust.tl3_min_likes_received")).thenReturn(20);
        when(config.getInt("forum.trust.link_min_level")).thenReturn(1);
        when(config.getInt("forum.trust.wiki_edit_min_level")).thenReturn(1);

        JsonMapper jsonMapper = JsonMapper.builder().build();
        AuditLogService auditLogService = mock(AuditLogService.class);
        trustService = new ForumTrustLevelService(trustMapper, config, penaltyGuard, auditLogService);
        boardService = new ForumBoardService(boardMapper, modMapper, boardSubMapper, config, auditLogService);
        topicService = new ForumTopicService(topicMapper, postMapper, boardMapper, pollMapper,
                boardService, trustService, config, penaltyGuard, jsonMapper, auditLogService);
        fursonaMapper = mock(FursonaMapper.class);
        fursuitMapper = mock(FursuitMapper.class);
        conventionMapper = mock(ConventionMapper.class);
        artworkMapper = mock(ArtworkMapper.class);
        albumMapper = mock(AlbumMapper.class);
        topicService.setEmbedMappers(fursonaMapper, fursuitMapper, conventionMapper, artworkMapper, albumMapper);
        postService = new ForumPostService(postMapper, revisionMapper, likeMapper, reactionMapper,
                topicMapper, boardMapper, topicSubMapper, topicService, boardService,
                trustService, config, penaltyGuard, redis, auditLogService);
        engagementService = new ForumEngagementService(readStateMapper, topicSubMapper, bookmarkMapper,
                draftMapper, pollMapper, pollVoteMapper, topicMapper, trustService, config, jsonMapper);
    }

    @Test
    void anonymousTopicShouldMaskPublicAuthorButRevealToAdminAndValidateEmbedsAndPoll() {
        ForumBoard board = new ForumBoard();
        board.setId(1L);
        board.setSlug("general");
        board.setPrefixes(List.of("闲聊"));
        board.setAllowAnonymous(true);
        board.setAllowPolls(true);
        board.setAllowWiki(true);
        board.setAllowSolved(true);
        board.setMinTrustLevel(0);
        board.setIsArchived(false);
        board.setDefaultSlowModeSeconds(0);
        when(boardMapper.selectById(1L)).thenReturn(board);

        AtomicLong idGen = new AtomicLong(100);
        doAnswer(inv -> {
            ((ForumTopic) inv.getArgument(0)).setId(idGen.incrementAndGet());
            return 1;
        }).when(topicMapper).insert(any(ForumTopic.class));
        doAnswer(inv -> {
            ((ForumPost) inv.getArgument(0)).setId(idGen.incrementAndGet());
            return 1;
        }).when(postMapper).insert(any(ForumPost.class));
        doAnswer(inv -> {
            ((ForumPoll) inv.getArgument(0)).setId(idGen.incrementAndGet());
            return 1;
        }).when(pollMapper).insert(any(ForumPoll.class));

        Fursona publicSona = new Fursona();
        publicSona.setId(99L);
        publicSona.setOwnerUserId(42L);
        publicSona.setVisibility("PUBLIC");
        when(fursonaMapper.selectById(99L)).thenReturn(publicSona);

        Map<String, Object> created = topicService.createTopic(
                1L, 42L, "Test Anon Topic", "闲聊", "Hello furry world!",
                List.of("fursuit"),
                List.of(Map.of("type", "FURSONA", "id", "99", "label", "StarFox")),
                true, false,
                "Favorite snack?", List.of("Cookies", "Tea"), false, null);

        @SuppressWarnings("unchecked")
        Map<String, Object> maskedTopic = (Map<String, Object>) created.get("topic");
        assertThat(maskedTopic.get("isAnonymous")).isEqualTo(true);
        assertThat(maskedTopic.get("authorUserId")).isNull();
        assertThat(String.valueOf(maskedTopic.get("anonymousAlias"))).startsWith("匿名小兽#");
        assertThat(created.get("poll")).isNotNull();

        ForumTopic rawTopic = new ForumTopic();
        rawTopic.setId(101L);
        rawTopic.setAuthorUserId(42L);
        rawTopic.setAnonymousAlias(String.valueOf(maskedTopic.get("anonymousAlias")));
        when(topicMapper.selectById(101L)).thenReturn(rawTopic);

        Map<String, Object> revealed = topicService.revealAnonymousAuthor("TOPIC", 101L, 1L);
        assertThat(revealed.get("realAuthorUserId")).isEqualTo(42L);
    }

    @Test
    void trustLevelShouldGateExternalLinksAndWikiEditsAndCapBannedUsers() {
        ForumUserTrustLevel tl0 = new ForumUserTrustLevel();
        tl0.setUserId(10L);
        tl0.setTrustLevel(0);
        tl0.setPostsRead(2);
        tl0.setPostsCreated(0);
        tl0.setLikesReceived(0);
        tl0.setManualLocked(false);
        when(trustMapper.selectById(10L)).thenReturn(tl0);

        ForumBoard board = new ForumBoard();
        board.setId(1L);
        board.setMinTrustLevel(0);
        board.setIsArchived(false);
        board.setPrefixes(List.of());
        when(boardMapper.selectById(1L)).thenReturn(board);

        assertThatThrownBy(() -> topicService.createTopic(
                1L, 10L, "Link test", "", "Check https://example.com",
                List.of(), List.of(), false, false, null, null, false, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);

        tl0.setPostsRead(25);
        tl0.setPostsCreated(5);
        assertThat(trustService.getOrComputeTrustLevel(10L)).isEqualTo(1);

        when(penaltyGuard.isBanned(10L)).thenReturn(true);
        assertThat(trustService.getOrComputeTrustLevel(10L)).isEqualTo(0);
    }

    @Test
    void slowModeLockedTopicAndPostRevisionShouldWork() {
        ForumBoard board = new ForumBoard();
        board.setId(1L);
        board.setAllowAnonymous(false);
        board.setIsArchived(false);
        when(boardMapper.selectById(1L)).thenReturn(board);

        ForumTopic topic = new ForumTopic();
        topic.setId(50L);
        topic.setBoardId(1L);
        topic.setAuthorUserId(10L);
        topic.setTitle("Hot debate");
        topic.setModerationStatus("APPROVED");
        topic.setIsLocked(false);
        topic.setIsSunk(false);
        topic.setIsWiki(false);
        topic.setSlowModeSeconds(60);
        topic.setLastPostNumber(1);
        when(topicMapper.selectById(50L)).thenReturn(topic);

        when(valueOps.setIfAbsent(eq("fs:forum:slow:50:20"), eq("1"), eq(Duration.ofSeconds(60))))
                .thenReturn(false);
        assertThatThrownBy(() -> postService.createPost(50L, 20L, "USER", "Too fast", null, false))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.RATE_LIMITED);

        topic.setIsLocked(true);
        assertThatThrownBy(() -> postService.createPost(50L, 20L, "USER", "Locked reply", null, false))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);

        ForumPost post = new ForumPost();
        post.setId(77L);
        post.setTopicId(50L);
        post.setPostNumber(1);
        post.setAuthorUserId(10L);
        post.setContentMd("Original text");
        post.setIsWikiEditable(false);
        post.setEditCount(0);
        post.setCreatedAt(OffsetDateTime.now());
        when(postMapper.selectById(77L)).thenReturn(post);

        Map<String, Object> edited = postService.editPost(77L, 10L, "USER", "Updated text", "fix typo");
        assertThat(edited.get("contentMd")).isEqualTo("Updated text");
        assertThat(edited.get("editCount")).isEqualTo(1);
        verify(revisionMapper).insert(any(ForumPostRevision.class));
    }

    @Test
    void reactionsPollValidationAndRssShouldWork() {
        ForumPost post = new ForumPost();
        post.setId(88L);
        post.setTopicId(50L);
        when(postMapper.selectById(88L)).thenReturn(post);

        assertThatThrownBy(() -> postService.addReaction(88L, 10L, "INVALID_EMOJI"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
        postService.addReaction(88L, 10L, "paw");
        verify(reactionMapper).addReaction(88L, 10L, "PAW");

        ForumPoll poll = new ForumPoll();
        poll.setId(9L);
        poll.setQuestion("Next meetup?");
        poll.setOptionsJson("[\"Sat\",\"Sun\"]");
        poll.setMultipleChoice(false);
        when(pollMapper.selectById(9L)).thenReturn(poll);
        assertThatThrownBy(() -> engagementService.votePoll(9L, 10L, List.of(0, 1)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        when(topicMapper.selectList(any())).thenReturn(List.of());
        String rss = topicService.buildRssXml(null);
        assertThat(rss).contains("<rss version=\"2.0\">").contains("FuzzStar Forum");
    }

    @Test
    void mergeAndSplitShouldMovePostsAndLockSource() {
        ForumBoard board = new ForumBoard();
        board.setId(1L);
        when(boardMapper.selectById(1L)).thenReturn(board);

        ForumTopic src = new ForumTopic();
        src.setId(10L); src.setBoardId(1L); src.setModerationStatus("APPROVED"); src.setLastPostNumber(2);
        ForumTopic dst = new ForumTopic();
        dst.setId(20L); dst.setBoardId(1L); dst.setModerationStatus("APPROVED"); dst.setLastPostNumber(3); dst.setReplyCount(2);
        when(topicMapper.selectById(10L)).thenReturn(src);
        when(topicMapper.selectById(20L)).thenReturn(dst);

        ForumPost p1 = new ForumPost(); p1.setId(101L); p1.setTopicId(10L); p1.setPostNumber(1); p1.setAuthorUserId(5L);
        ForumPost p2 = new ForumPost(); p2.setId(102L); p2.setTopicId(10L); p2.setPostNumber(2); p2.setAuthorUserId(6L);
        when(postMapper.selectList(any())).thenReturn(List.of(p1, p2));

        Map<String, Object> merged = topicService.mergeTopics(10L, 20L, 1L, "ADMIN");
        assertThat(merged.get("movedPosts")).isEqualTo(2);
        assertThat(src.getIsLocked()).isTrue();
        assertThat(dst.getLastPostNumber()).isEqualTo(5);

        doAnswer(inv -> {
            ((ForumTopic) inv.getArgument(0)).setId(30L);
            return 1;
        }).when(topicMapper).insert(any(ForumTopic.class));
        Map<String, Object> split = topicService.splitTopic(20L, List.of(101L, 102L), 1L, "Split Topic", 1L, "ADMIN");
        assertThat(split.get("newTopicId")).isEqualTo(30L);
        assertThat(split.get("movedPosts")).isEqualTo(2);
    }

    @Test
    void embedValidationShouldRejectMissingDeletedAndPrivateTargets() {
        ForumBoard board = new ForumBoard();
        board.setId(1L);
        board.setMinTrustLevel(0);
        board.setIsArchived(false);
        board.setPrefixes(List.of());
        when(boardMapper.selectById(1L)).thenReturn(board);

        // Non-numeric ID
        assertThatThrownBy(() -> topicService.createTopic(
                1L, 42L, "Bad ID", "", "body",
                List.of(), List.of(Map.of("type", "FURSONA", "id", "abc")),
                false, false, null, null, false, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        // Nonexistent target
        when(fursonaMapper.selectById(404L)).thenReturn(null);
        assertThatThrownBy(() -> topicService.createTopic(
                1L, 42L, "Missing", "", "body",
                List.of(), List.of(Map.of("type", "FURSONA", "id", "404")),
                false, false, null, null, false, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.NOT_FOUND);

        // Private target owned by another user
        Fursona privateSona = new Fursona();
        privateSona.setId(77L);
        privateSona.setOwnerUserId(999L);
        privateSona.setVisibility("PRIVATE");
        when(fursonaMapper.selectById(77L)).thenReturn(privateSona);
        assertThatThrownBy(() -> topicService.createTopic(
                1L, 42L, "Private", "", "body",
                List.of(), List.of(Map.of("type", "FURSONA", "id", "77")),
                false, false, null, null, false, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);

        // Unpublished convention
        Convention draftCon = new Convention();
        draftCon.setId(88L);
        draftCon.setStatus("DRAFT");
        when(conventionMapper.selectById(88L)).thenReturn(draftCon);
        assertThatThrownBy(() -> topicService.createTopic(
                1L, 42L, "DraftCon", "", "body",
                List.of(), List.of(Map.of("type", "CONVENTION", "id", "88")),
                false, false, null, null, false, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void deletePostAndSplitTopicShouldSyncBoardAndTopicCounts() {
        ForumBoard board1 = new ForumBoard(); board1.setId(1L);
        ForumBoard board2 = new ForumBoard(); board2.setId(2L);
        when(boardMapper.selectById(1L)).thenReturn(board1);
        when(boardMapper.selectById(2L)).thenReturn(board2);

        ForumTopic topic = new ForumTopic();
        topic.setId(50L); topic.setBoardId(1L); topic.setAuthorUserId(10L);
        topic.setModerationStatus("APPROVED"); topic.setReplyCount(3);
        when(topicMapper.selectById(50L)).thenReturn(topic);

        ForumPost reply = new ForumPost();
        reply.setId(201L); reply.setTopicId(50L); reply.setPostNumber(2); reply.setAuthorUserId(10L);
        when(postMapper.selectById(201L)).thenReturn(reply);

        postService.deletePost(201L, 10L, "USER");
        verify(topicMapper, atLeastOnce()).update(isNull(), any());
        verify(boardMapper, atLeastOnce()).update(isNull(), any());

        clearInvocations(topicMapper, boardMapper);
        ForumPost p2 = new ForumPost(); p2.setId(202L); p2.setTopicId(50L); p2.setPostNumber(3); p2.setAuthorUserId(10L);
        when(postMapper.selectList(any())).thenReturn(List.of(p2));
        doAnswer(inv -> {
            ((ForumTopic) inv.getArgument(0)).setId(60L);
            return 1;
        }).when(topicMapper).insert(any(ForumTopic.class));

        topicService.splitTopic(50L, List.of(202L), 2L, "Cross-board Split", 1L, "ADMIN");
        verify(topicMapper, times(1)).update(isNull(), any());
        verify(boardMapper, times(2)).update(isNull(), any());
    }
}
