package com.fuzstar.backend.search;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/search")
@Tag(name = "Search (Postgres + Reserved Elasticsearch SPI)")
public class SearchController {

    private final SearchService searchService;

    public SearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping
    @RequireFeature(configKey = "feature.search.enabled")
    @RateLimit(configKey = "ratelimit.default_per_minute")
    @Operation(summary = "Search fursonas, artworks, and pure-info conventions (provider controlled by search.provider)")
    public ApiResponse<Map<String, Object>> search(@RequestParam(required = false) String q,
                                                   @RequestParam(required = false) String species,
                                                   @RequestParam(required = false) String kind,
                                                   @RequestParam(required = false) String city,
                                                   @RequestParam(defaultValue = "20") int limit) {
        if (tooLong(q, 100) || tooLong(species, 64) || tooLong(kind, 32) || tooLong(city, 64)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Search parameter too long");
        }
        return ApiResponse.ok(searchService.searchAll(q, species, kind, city, limit));
    }

    private static boolean tooLong(String value, int max) {
        return value != null && value.length() > max;
    }
}
