package com.fuzstar.backend.platform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/search")
@Tag(name = "Search - Faceted & Trending Tags")
public class FacetedSearchController {

    private final ArtworkMapper artworkMapper;

    public FacetedSearchController(ArtworkMapper artworkMapper) {
        this.artworkMapper = artworkMapper;
    }

    @GetMapping("/trending-tags")
    @Operation(summary = "Pure count-based trending public tags (no opaque recommendation algorithm)")
    public ApiResponse<List<Map<String, Object>>> trendingTags(@RequestParam(defaultValue = "20") int limit) {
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
        int safe = Math.max(1, Math.min(50, limit));
        List<Map<String, Object>> result = counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(safe)
                .map(e -> Map.<String, Object>of("tag", e.getKey(), "count", e.getValue()))
                .toList();
        return ApiResponse.ok(result);
    }

    @GetMapping("/faceted")
    @Operation(summary = "Multi-filter chronological search by kind, tag, and keyword")
    public ApiResponse<List<Artwork>> faceted(@RequestParam(required = false) String kind,
                                              @RequestParam(required = false) String tag,
                                              @RequestParam(required = false) String q,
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
        int safe = Math.max(1, Math.min(50, limit));
        List<Artwork> rows = artworkMapper.selectList(wrapper.orderByDesc(Artwork::getCreatedAt).last("LIMIT 200"));
        if (tag != null && !tag.isBlank()) {
            String target = tag.trim().toLowerCase(Locale.ROOT);
            rows = rows.stream()
                    .filter(a -> a.getTags() != null && a.getTags().stream().anyMatch(t -> target.equalsIgnoreCase(t)))
                    .limit(safe)
                    .toList();
        } else {
            rows = rows.stream().limit(safe).toList();
        }
        return ApiResponse.ok(rows);
    }
}
