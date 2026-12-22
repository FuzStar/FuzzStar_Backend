package com.fuzstar.backend.gallery.ranking;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.gallery.model.Artwork;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class FeedRankingRouter {

    private final DynamicConfigService configService;
    private final Map<String, FeedRankingStrategy> strategies;

    public FeedRankingRouter(DynamicConfigService configService, List<FeedRankingStrategy> strategyList) {
        this.configService = configService;
        this.strategies = strategyList.stream()
                .collect(Collectors.toMap(s -> s.strategyName().toUpperCase(), Function.identity()));
    }

    public FeedRankingStrategy activeStrategy() {
        String key = configService.getString("feed.ranking.strategy").trim().toUpperCase();
        return strategies.getOrDefault(key, strategies.get("CHRONOLOGICAL"));
    }

    public List<Artwork> rank(List<Artwork> candidates, Long viewerId) {
        return activeStrategy().rank(candidates, viewerId);
    }
}
