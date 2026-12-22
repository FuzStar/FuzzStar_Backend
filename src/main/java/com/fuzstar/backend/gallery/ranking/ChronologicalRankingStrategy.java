package com.fuzstar.backend.gallery.ranking;

import com.fuzstar.backend.gallery.model.Artwork;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ChronologicalRankingStrategy implements FeedRankingStrategy {
    @Override
    public String strategyName() {
        return "CHRONOLOGICAL";
    }

    @Override
    public List<Artwork> rank(List<Artwork> candidates, Long viewerId) {
        return candidates;
    }
}
