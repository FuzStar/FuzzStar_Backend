package com.fuzstar.backend.engagement;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.engagement.mapper.*;
import com.fuzstar.backend.engagement.model.CommunityPoll;
import com.fuzstar.backend.engagement.model.CommunityPollOption;
import com.fuzstar.backend.engagement.service.CommunityInteractionService;
import com.fuzstar.backend.social.service.NotificationSseHub;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class CommunityInteractionAndSseTest {

    @Test
    void pollsReactionsMentionsAndSseHubShouldWork() {
        CommunityPollMapper pollMapper = mock(CommunityPollMapper.class);
        CommunityPollOptionMapper optMapper = mock(CommunityPollOptionMapper.class);
        CommunityPollVoteMapper voteMapper = mock(CommunityPollVoteMapper.class);
        ConventionPhotoSpotMapper spotMapper = mock(ConventionPhotoSpotMapper.class);
        ConventionMeetupMapper meetupMapper = mock(ConventionMeetupMapper.class);
        ContentReactionMapper reactionMapper = mock(ContentReactionMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);

        when(cfg.getBoolean("feature.polls.enabled")).thenReturn(true);
        when(cfg.getInt("engagement.poll.max_options")).thenReturn(4);
        when(cfg.getCsvList("engagement.reactions.allowed_codes")).thenReturn(List.of("PAW", "SPARKLE"));
        when(cfg.getLong("engagement.sse.timeout_ms")).thenReturn(60_000L);

        CommunityInteractionService svc = new CommunityInteractionService(
                pollMapper, optMapper, voteMapper, spotMapper, meetupMapper, reactionMapper, cfg);

        Map<String, Object> created = svc.createPoll(1L, "Next prompt?", "GLOBAL", null, List.of("Winter", "Neon"), 24);
        assertThat(created.get("poll")).isNotNull();

        CommunityPoll poll = (CommunityPoll) created.get("poll");
        poll.setId(10L);
        poll.setExpiresAt(OffsetDateTime.now().plusHours(12));
        CommunityPollOption opt = new CommunityPollOption();
        opt.setId(101L);
        opt.setPollId(10L);
        opt.setVoteCount(0);
        when(pollMapper.selectById(10L)).thenReturn(poll);
        when(optMapper.selectById(101L)).thenReturn(opt);
        when(voteMapper.selectCount(any())).thenReturn(0L);
        svc.vote(10L, 101L, 2L);
        assertThat(opt.getVoteCount()).isEqualTo(1);

        assertThatThrownBy(() -> svc.toggleReaction("ARTWORK", 1L, 2L, "INVALID"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(svc.toggleReaction("ARTWORK", 1L, 2L, "paw").get("active")).isEqualTo(true);

        assertThat(CommunityInteractionService.extractMentionedUsernames("Hi @fox_art and @snow_leopard!"))
                .containsExactly("fox_art", "snow_leopard");

        NotificationSseHub hub = new NotificationSseHub(cfg);
        SseEmitter emitter = hub.subscribe(99L);
        assertThat(emitter).isNotNull();
        assertThat(hub.activeSubscriberCount(99L)).isEqualTo(1);
    }
}
