package com.fuzstar.backend.platform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.platform.mapper.TrendingTagSnapshotMapper;
import com.fuzstar.backend.platform.model.TrendingTagSnapshot;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/search")
@Tag(name = "Search - Faceted & Trending Tags")
public class FacetedSearchController {

    private final ArtworkMapper artworkMapper;
    @Autowired(required = false)
    private TrendingTagSnapshotMapper snapshotMapper;

    public FacetedSearchController(ArtworkMapper artworkMapper) {
        this.artworkMapper = artworkMapper;
    }

    @GetMapping("/trending-tags")
    @Operation(summary = "Count-based trending public tags (uses PostgreSQL snapshot table when populated)")
    public ApiResponse<List<Map<String, Object>>> trendingTags(@RequestParam(defaultValue = "20") int limit) {
        int safe = Math.max(1, Math.min(50, limit));
        if (snapshotMapper != null) {
            List<TrendingTagSnapshot> snaps = snapshotMapper.selectList(new LambdaQueryWrapper<TrendingTagSnapshot>()
                    .orderByDesc(TrendingTagSnapshot::getArtworkCount)
                    .last("LIMIT " + safe));
            if (snaps != null && !snaps.isEmpty()) {
                return ApiResponse.ok(snaps.stream()
                        .map(s -> Map.<String, Object>of("tag", s.getTag(), "count", s.getArtworkCount()))
                        .toList());
            }
        }
        List<Artwork> recent = artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getCreatedAt)
                .last("LIMIT 200"));
        Map<String, Long> counts = new HashMap<>();
        for (Artwork a : recent) {
            if (a.getTags() != null) {
                for (String t : a.getTags()) {
                    if (t != null && !t.isBlank()) {
                        counts.merge(t.trim().toLowerCase(Locale.ROOT), 1L, Long::sum);
                    }
                }
            }
        }
        List<Map<String, Object>> result = counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(safe)
                .map(e -> Map.<String, Object>of("tag", e.getKey(), "count", e.getValue()))
                .toList();
        return ApiResponse.ok(result);
    }

    public ApiResponse<List<Artwork>> faceted(String kind, String tag, String q, int limit) {
        return faceted(kind, tag, q, null, limit);
    }

    @GetMapping("/faceted")
    @Operation(summary = "Multi-filter chronological search by kind, tag (PostgreSQL GIN), keyword (pg_trgm), and cursor")
    public ApiResponse<List<Artwork>> faceted(@RequestParam(required = false) String kind,
                                              @RequestParam(required = false) String tag,
                                              @RequestParam(required = false) String q,
                                              @RequestParam(required = false) Long cursor,
                                              @RequestParam(defaultValue = "20") int limit) {
        LambdaQueryWrapper<Artwork> wrapper = new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt);
        if (kind != null && !kind.isBlank()) {
            wrapper.eq(Artwork::getKind, kind.trim().toUpperCase(Locale.ROOT));
        }
        if (q != null && !q.isBlank()) {
            String query = q.trim();
            wrapper.like(Artwork::getTitle, query.length() > 100 ? query.substring(0, 100) : query);
        }
        if (tag != null && !tag.isBlank()) {
            wrapper.apply("EXISTS (SELECT 1 FROM unnest(tags) t WHERE lower(t) = lower({0}))", tag.trim());
        }
        if (cursor != null) {
            wrapper.lt(Artwork::getId, cursor);
        }
        int safe = Math.max(1, Math.min(50, limit));
        List<Artwork> rows = artworkMapper.selectList(wrapper
                .orderByDesc(Artwork::getId)
                .last("LIMIT " + safe));
        return ApiResponse.ok(rows);
    }
}
