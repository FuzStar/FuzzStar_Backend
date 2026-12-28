package com.fuzstar.backend.platform.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.platform.service.FacetedSearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/search")
@Tag(name = "Search - Faceted & Trending Tags")
public class FacetedSearchController {

    private final FacetedSearchService searchService;

    public FacetedSearchController(FacetedSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/trending-tags")
    @Operation(summary = "Count-based trending public tags (uses PostgreSQL snapshot table when populated)")
    public ApiResponse<List<Map<String, Object>>> trendingTags(@RequestParam(defaultValue = "20") int limit) {
        return ApiResponse.ok(searchService.trendingTags(limit));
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
        return ApiResponse.ok(searchService.faceted(kind, tag, q, cursor, limit));
    }
}
