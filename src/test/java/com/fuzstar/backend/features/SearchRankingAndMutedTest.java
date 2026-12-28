package com.fuzstar.backend.features;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.ranking.ChronologicalRankingStrategy;
import com.fuzstar.backend.gallery.ranking.FeedRankingRouter;
import com.fuzstar.backend.search.ElasticsearchSearchGateway;
import com.fuzstar.backend.search.PostgresSearchGateway;
import com.fuzstar.backend.search.SearchService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.controller.MutedFilterController;
import com.fuzstar.backend.social.mapper.UserMutedFilterMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SearchRankingAndMutedTest {

    @Test
    void searchServiceShouldRouteBetweenPostgresAndReservedElasticsearchSpi() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        PostgresSearchGateway pg = mock(PostgresSearchGateway.class);
        when(pg.providerName()).thenReturn("POSTGRES");
        ElasticsearchSearchGateway es = new ElasticsearchSearchGateway();
        SearchService service = new SearchService(cfg, List.of(pg, es));

        when(cfg.getString("search.provider")).thenReturn("POSTGRES");
        assertThat(service.activeGateway().providerName()).isEqualTo("POSTGRES");

        when(cfg.getString("search.provider")).thenReturn("ELASTICSEARCH");
        assertThat(service.activeGateway().providerName()).isEqualTo("ELASTICSEARCH");
    }

    @Test
    void feedRankingRouterShouldDefaultToChronological() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getString("feed.ranking.strategy")).thenReturn("CHRONOLOGICAL");
        FeedRankingRouter router = new FeedRankingRouter(cfg, List.of(new ChronologicalRankingStrategy()));
        Artwork a = new Artwork();
        a.setId(1L);
        assertThat(router.rank(List.of(a), 10L)).containsExactly(a);
    }

    @Test
    void mutedFilterControllerShouldEnforceDynamicMaxCount() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getInt("identity.muted_filters.max_count")).thenReturn(2);
        UserMutedFilterMapper mapper = mock(UserMutedFilterMapper.class);
        when(mapper.selectCount(any())).thenReturn(2L);

        com.fuzstar.backend.social.service.MutedFilterService service =
                new com.fuzstar.backend.social.service.MutedFilterService(mapper, cfg);
        MutedFilterController controller = new MutedFilterController(service);
        AuthPrincipal me = new AuthPrincipal(10L, "fox", "USER", 1, "jti");
        assertThatThrownBy(() -> controller.add(new MutedFilterController.AddFilterRequest("TAG", "spoiler"), me))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
