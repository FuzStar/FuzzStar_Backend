package com.fuzstar.backend.gallery.ranking;

import com.fuzstar.backend.gallery.model.Artwork;

import java.util.List;

/**
 * Reserved Feed Ranking Algorithm SPI.
 * Active default is CHRONOLOGICAL (avoids domestic algorithm filing requirements).
 */
public interface FeedRankingStrategy {
    String strategyName();
    List<Artwork> rank(List<Artwork> candidates, Long viewerId);
}
