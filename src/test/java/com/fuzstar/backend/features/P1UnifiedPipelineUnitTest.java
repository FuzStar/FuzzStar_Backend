package com.fuzstar.backend.features;

import com.fuzstar.backend.common.api.CursorPage;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.compliance.age.service.MinorProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.creator.mapper.CreatorCommissionBoardMapper;
import com.fuzstar.backend.creator.mapper.CreatorQueueSlotMapper;
import com.fuzstar.backend.creator.model.CreatorCommissionBoard;
import com.fuzstar.backend.creator.schedule.mapper.CreatorCommissionProfileMapper;
import com.fuzstar.backend.creator.schedule.mapper.CreatorScheduleSlotMapper;
import com.fuzstar.backend.creator.schedule.mapper.CreatorStatusSubscriptionMapper;
import com.fuzstar.backend.creator.schedule.service.CreatorScheduleService;
import com.fuzstar.backend.dm.enhanced.DmEnhancedService;
import com.fuzstar.backend.dm.enhanced.DmSseHub;
import com.fuzstar.backend.dm.mapper.DmConversationHideMapper;
import com.fuzstar.backend.dm.mapper.DmConversationMapper;
import com.fuzstar.backend.dm.mapper.DmMessageMapper;
import com.fuzstar.backend.dm.model.DmMessage;
import com.fuzstar.backend.dm.service.DirectMessageService;
import com.fuzstar.backend.forum.enhanced.mapper.ForumPostDraftMapper;
import com.fuzstar.backend.forum.enhanced.mapper.ForumPostEditRevisionMapper;
import com.fuzstar.backend.forum.enhanced.mapper.ForumThreadSubscriptionMapper;
import com.fuzstar.backend.forum.enhanced.service.ForumEnhancedService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkFursonaTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.service.ArtworkService;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.recommendation.mapper.UserInterestSignalMapper;
import com.fuzstar.backend.recommendation.model.UserInterestSignal;
import com.fuzstar.backend.recommendation.service.RecommendationEngineService;
import com.fuzstar.backend.search.PostgresSearchGateway;
import com.fuzstar.backend.search.SearchService;
import com.fuzstar.backend.search.synonym.mapper.SearchSynonymMapper;
import com.fuzstar.backend.search.synonym.model.SearchSynonym;
import com.fuzstar.backend.search.synonym.service.SearchSynonymService;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.mapper.UserMutedFilterMapper;
import com.fuzstar.backend.social.model.UserMutedFilter;
import com.fuzstar.backend.social.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class P1UnifiedPipelineUnitTest {

    @Test
    @SuppressWarnings("unchecked")
    void artworkFeedShouldUseRecommendationEngineMultiHopMutedFilterAndSupportOptOut() {
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        UserMutedFilterMapper mutedMapper = mock(UserMutedFilterMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("feed.recommendation.allow_user_opt_out", true)).thenReturn(true);
        when(cfg.getString("feed.recommendation.strategy", "PERSONALIZED_SCORE")).thenReturn("PERSONALIZED_SCORE");
        when(cfg.getInt("feed.recommendation.ab_personalized_percent", 100)).thenReturn(100);
        when(cfg.getString("feed.recommendation.weights_json", "{}")).thenReturn("{}");
        when(cfg.getInt("feed.recommendation.cold_start.boost_hours", 12)).thenReturn(12);
        when(cfg.getInt("feed.recommendation.diversity.max_per_author_in_page", 2)).thenReturn(2);

        UserInterestSignalMapper sigMapper = mock(UserInterestSignalMapper.class);
        UserInterestSignal sig = new UserInterestSignal();
        sig.setSignalType("TAG");
        sig.setTargetKey("fursuit");
        sig.setWeight(8.0);
        when(sigMapper.selectList(any())).thenReturn(List.of(sig));

        RecommendationEngineService recEngine = new RecommendationEngineService(
                sigMapper, cfg, JsonMapper.builder().build());

        ArtworkService artworkService = new ArtworkService(
                artworkMapper, mock(ArtworkFursonaTagMapper.class), mock(FursonaMapper.class),
                mock(UserPrivacySettingMapper.class), mock(AbacPolicyEngine.class),
                mock(SensitiveWordSafetyAdapter.class), cfg);
        ReflectionTestUtils.setField(artworkService, "recommendationEngineService", recEngine);
        ReflectionTestUtils.setField(artworkService, "mutedFilterMapper", mutedMapper);

        UserMutedFilter mf = new UserMutedFilter();
        mf.setFilterType("TAG");
        mf.setFilterValue("spoiler");
        when(mutedMapper.selectList(any())).thenReturn(List.of(mf));

        OffsetDateTime now = OffsetDateTime.now();
        Artwork mutedArt = new Artwork();
        mutedArt.setId(300L);
        mutedArt.setAuthorUserId(10L);
        mutedArt.setTags(List.of("spoiler"));
        mutedArt.setPublishedAt(now);

        Artwork normalArt = new Artwork();
        normalArt.setId(200L);
        normalArt.setAuthorUserId(20L);
        normalArt.setTags(List.of("sketch"));
        normalArt.setLikeCount(1);
        normalArt.setPublishedAt(now.minusHours(1));

        Artwork preferredArt = new Artwork();
        preferredArt.setId(100L);
        preferredArt.setAuthorUserId(30L);
        preferredArt.setTags(List.of("fursuit"));
        preferredArt.setLikeCount(1);
        preferredArt.setPublishedAt(now.minusHours(2));

        when(artworkMapper.selectList(any())).thenReturn(List.of(mutedArt, normalArt, preferredArt));

        // Personalized feed filters out muted "spoiler" and ranks "fursuit" first
        CursorPage<Artwork> rankedPage = artworkService.feed(null, null, null, 10, 7L, false);
        assertThat(rankedPage.items()).extracting(Artwork::getId).containsExactly(100L, 200L);

        // One-click chronological opt-out preserves pure chronological order (200L before 100L)
        CursorPage<Artwork> chronoPage = artworkService.feed(null, null, null, 10, 7L, true);
        assertThat(chronoPage.items()).extracting(Artwork::getId).containsExactly(200L, 100L);
    }

    @Test
    void searchServiceShouldExpandSynonymsIntoGateway() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getString("search.provider")).thenReturn("PG_FTS_TRGM");
        when(cfg.getBoolean("search.synonyms.enabled", true)).thenReturn(true);

        SearchSynonymMapper synMapper = mock(SearchSynonymMapper.class);
        SearchSynonym syn = new SearchSynonym();
        syn.setCanonicalTerm("设子");
        syn.setAliases(List.of("OC", "兽设"));
        syn.setEnabled(true);
        when(synMapper.selectList(any())).thenReturn(List.of(syn));
        SearchSynonymService synService = new SearchSynonymService(synMapper, cfg);

        PostgresSearchGateway pg = mock(PostgresSearchGateway.class);
        when(pg.providerName()).thenReturn("POSTGRES");
        when(pg.searchFursonas(any(List.class), any(), anyInt())).thenReturn(List.of());
        when(pg.searchArtworks(any(List.class), any(), anyInt())).thenReturn(List.of());
        when(pg.searchConventions(any(List.class), any(), anyInt())).thenReturn(List.of());

        SearchService searchService = new SearchService(cfg, List.of(pg));
        ReflectionTestUtils.setField(searchService, "synonymService", synService);

        Map<String, Object> result = searchService.searchAll("OC", null, null, null, 20);
        assertThat((List<String>) result.get("expandedTerms")).contains("OC", "设子", "兽设");
        verify(pg).searchFursonas(argThat((List<String> terms) -> terms.contains("设子") && terms.contains("OC")), eq(null), eq(20));
    }

    @Test
    void dmLeadShouldValidateInternalCardsAndPushSse() {
        DmConversationMapper convMapper = mock(DmConversationMapper.class);
        DmMessageMapper msgMapper = mock(DmMessageMapper.class);
        DmConversationHideMapper hideMapper = mock(DmConversationHideMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("feature.dm.enabled")).thenReturn(true);
        when(cfg.getInt("dm.lead.max_length")).thenReturn(200);
        when(cfg.getBoolean("dm.intro.forbid_urls")).thenReturn(true);
        when(cfg.getInt("dm.lead.daily_limit_per_user")).thenReturn(5);
        when(cfg.getBoolean("dm.icebreaker.allow_internal_card", true)).thenReturn(true);
        when(cfg.getString(eq("dm.icebreaker.allowed_card_types"), anyString()))
                .thenReturn("[\"ARTWORK_CLAIM\",\"MEETUP_INVITE\",\"FURSONA_REF\"]");

        MinorProtectionService minorSvc = mock(MinorProtectionService.class);
        when(minorSvc.getEffectiveTier(any())).thenReturn("ADULT");
        SensitiveWordSafetyAdapter safety = mock(SensitiveWordSafetyAdapter.class);
        when(safety.sanitizePlainText(anyString())).thenAnswer(i -> i.getArgument(0));
        when(safety.checkText(anyString())).thenReturn(ContentSafetyGateway.SafetyCheckResult.pass());
        PiiProtectionService pii = mock(PiiProtectionService.class);
        when(pii.encrypt(anyString())).thenReturn("enc");

        DirectMessageService dmService = new DirectMessageService(
                convMapper, msgMapper, hideMapper, cfg, mock(AbacPolicyEngine.class),
                minorSvc, safety, pii, mock(AuditLogService.class),
                mock(NotificationService.class), mock(ReportMapper.class), mock(ApplicationEventPublisher.class));
        DmEnhancedService enh = new DmEnhancedService(cfg, JsonMapper.builder().build());
        DmSseHub sseHub = mock(DmSseHub.class);
        ReflectionTestUtils.setField(dmService, "dmEnhancedService", enh);
        ReflectionTestUtils.setField(dmService, "dmSseHub", sseHub);

        doAnswer(inv -> {
            DmMessage m = inv.getArgument(0);
            m.setId(999L);
            return 1;
        }).when(msgMapper).insert(any(DmMessage.class));

        // Disallowed card type rejected
        assertThatThrownBy(() -> dmService.sendLead(1L, 2L, "claim photo", "EXTERNAL_AD", 12L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        // Whitelisted internal card saved & SSE event pushed
        dmService.sendLead(1L, 2L, "Hi, spotted your fursuit in this photo", "ARTWORK_CLAIM", 88L);
        ArgumentCaptor<DmMessage> captor = ArgumentCaptor.forClass(DmMessage.class);
        verify(msgMapper).insert(captor.capture());
        assertThat(captor.getValue().getCardType()).isEqualTo("ARTWORK_CLAIM");
        assertThat(captor.getValue().getCardRefId()).isEqualTo(88L);
        verify(sseHub).pushToUser(eq(2L), eq("dm_lead"), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void forumEditLockAndCreatorBoardSyncShouldUnifyDualTracks() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get("forum:edit_lock:55")).thenReturn("100");

        ForumEnhancedService forumEnh = new ForumEnhancedService(
                mock(ForumPostDraftMapper.class), mock(ForumPostEditRevisionMapper.class),
                mock(ForumThreadSubscriptionMapper.class), mock(DynamicConfigService.class), redis);

        // Another user (200L) is blocked by user 100L's active edit lock
        assertThatThrownBy(() -> forumEnh.assertNotLockedByOther(55L, 200L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONFLICT);
        // Lock owner (100L) passes cleanly
        forumEnh.assertNotLockedByOther(55L, 100L);

        // V34 CreatorScheduleService syncs status into V23 CreatorCommissionBoardMapper
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("feature.creator_schedule.enabled", true)).thenReturn(true);
        when(cfg.getString(eq("creator_schedule.allowed_external_domains"), anyString()))
                .thenReturn("[\"mihuashi.com\",\"bilibili.com\"]");
        CreatorCommissionProfileMapper profileMapper = mock(CreatorCommissionProfileMapper.class);
        CreatorCommissionBoardMapper legacyBoardMapper = mock(CreatorCommissionBoardMapper.class);
        CreatorScheduleService schedSvc = new CreatorScheduleService(
                profileMapper, mock(CreatorScheduleSlotMapper.class),
                mock(CreatorStatusSubscriptionMapper.class), cfg, JsonMapper.builder().build());
        ReflectionTestUtils.setField(schedSvc, "legacyBoardMapper", legacyBoardMapper);
        ReflectionTestUtils.setField(schedSvc, "legacySlotMapper", mock(CreatorQueueSlotMapper.class));

        schedSvc.upsertProfile(10L, "FURSUIT_MAKER", "PAUSED", 3000, 8000, "CNY", 6,
                "", List.of("https://mihuashi.com/u/fox"), "Taking a short break");
        ArgumentCaptor<CreatorCommissionBoard> boardCaptor = ArgumentCaptor.forClass(CreatorCommissionBoard.class);
        verify(legacyBoardMapper).insert(boardCaptor.capture());
        assertThat(boardCaptor.getValue().getStatus()).isEqualTo("CLOSED");
        assertThat(boardCaptor.getValue().getHeadline()).isEqualTo("Taking a short break");
    }
}
