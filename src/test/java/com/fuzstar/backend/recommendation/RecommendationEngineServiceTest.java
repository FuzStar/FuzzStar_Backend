package com.fuzstar.backend.recommendation;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.recommendation.mapper.UserInterestSignalMapper;
import com.fuzstar.backend.recommendation.model.UserInterestSignal;
import com.fuzstar.backend.recommendation.service.RecommendationEngineService;
import com.fuzstar.backend.recommendation.service.RecommendationEngineService.CandidateItem;
import com.fuzstar.backend.recommendation.service.RecommendationEngineService.ScoredCandidate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RecommendationEngineServiceTest {

    @Test
    void shouldRankByPersonalizedTagMatchAndRespectOptOut() {
        UserInterestSignalMapper mapper = mock(UserInterestSignalMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("feed.recommendation.allow_user_opt_out", true)).thenReturn(true);
        when(cfg.getString("feed.recommendation.strategy", "PERSONALIZED_SCORE")).thenReturn("PERSONALIZED_SCORE");
        when(cfg.getInt("feed.recommendation.ab_personalized_percent", 100)).thenReturn(100);
        when(cfg.getString("feed.recommendation.weights_json", "{}")).thenReturn("{}");
        when(cfg.getInt("feed.recommendation.cold_start.boost_hours", 12)).thenReturn(12);
        when(cfg.getInt("feed.recommendation.diversity.max_per_author_in_page", 2)).thenReturn(2);

        UserInterestSignal sig = new UserInterestSignal();
        sig.setSignalType("TAG");
        sig.setTargetKey("fursuit");
        sig.setWeight(5.0);
        when(mapper.selectList(any())).thenReturn(List.of(sig));

        RecommendationEngineService service = new RecommendationEngineService(mapper, cfg, JsonMapper.builder().build());
        OffsetDateTime now = OffsetDateTime.now();
        CandidateItem c1 = new CandidateItem(1L, 10L, 1, 0, 0, List.of("other"), now.minusHours(1));
        CandidateItem c2 = new CandidateItem(2L, 20L, 1, 0, 0, List.of("fursuit"), now.minusHours(2));

        List<ScoredCandidate> personalized = service.rankCandidates(1L, false, List.of(c1, c2));
        assertThat(personalized.get(0).itemId()).isEqualTo(2L);
        assertThat(personalized.get(0).scoreReasons()).contains("tag:fursuit");

        List<ScoredCandidate> optOut = service.rankCandidates(1L, true, List.of(c1, c2));
        assertThat(optOut.get(0).itemId()).isEqualTo(1L);
        assertThat(optOut.get(0).strategy()).isEqualTo("CHRONOLOGICAL");
    }
}
