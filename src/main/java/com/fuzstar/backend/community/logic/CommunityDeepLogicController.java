package com.fuzstar.backend.community.logic;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Content Warnings (CW), Series Collections & Relationship Tiers")
public class CommunityDeepLogicController {

    private final CommunityDeepLogicService service;

    public CommunityDeepLogicController(CommunityDeepLogicService service) {
        this.service = service;
    }

    @PutMapping("/content-warnings")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Attach or update Content Warning (CW) collapsible mask metadata")
    public ApiResponse<Map<String, Object>> upsertCw(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @Valid @RequestBody CwRequest req) {
        return ApiResponse.ok(service.upsertContentWarning(principal.userId(),
                req.targetType(), req.targetId(), req.cwTags(), req.summaryNote()));
    }

    @GetMapping("/content-warnings/{targetType}/{targetId}")
    @Operation(summary = "Get Content Warning (CW) mask metadata for an item")
    public ApiResponse<Map<String, Object>> getCw(@PathVariable String targetType, @PathVariable Long targetId) {
        return ApiResponse.ok(service.getContentWarning(targetType, targetId));
    }

    @PostMapping("/series")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create an ordered content series / collection")
    public ApiResponse<Map<String, Object>> createSeries(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @Valid @RequestBody CreateSeriesRequest req) {
        return ApiResponse.ok(service.createSeries(principal.userId(),
                req.title(), req.description(), req.visibility(), req.status()));
    }

    @PostMapping("/series/{seriesId}/items")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Add or reorder an item inside a content series")
    public ApiResponse<Map<String, Object>> addSeriesItem(@AuthenticationPrincipal AuthPrincipal principal,
                                                          @PathVariable Long seriesId,
                                                          @Valid @RequestBody AddSeriesItemRequest req) {
        return ApiResponse.ok(service.addSeriesItem(principal.userId(), seriesId,
                req.itemType(), req.itemId(), req.chapterLabel(), req.sortOrder() == null ? 0 : req.sortOrder()));
    }

    @GetMapping("/series/{seriesId}/items")
    @Operation(summary = "List items inside a content series in reading order")
    public ApiResponse<List<Map<String, Object>>> listSeriesItems(@PathVariable Long seriesId) {
        return ApiResponse.ok(service.listSeriesItems(seriesId));
    }

    @PutMapping("/social/relationships/{targetUserId}/tier")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Set relationship tier (FOLLOW / CLOSE_FRIEND / SPECIAL_CARE)")
    public ApiResponse<Map<String, Object>> setTier(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long targetUserId,
                                                    @Valid @RequestBody TierRequest req) {
        return ApiResponse.ok(service.setRelationshipTier(principal.userId(), targetUserId, req.tier()));
    }

    @GetMapping("/social/relationships/tiers")
    @Operation(summary = "List my tiered relationships")
    public ApiResponse<List<Map<String, Object>>> listTiers(@AuthenticationPrincipal AuthPrincipal principal,
                                                            @RequestParam(required = false) String tier) {
        return ApiResponse.ok(service.listRelationshipTiers(principal.userId(), tier));
    }

    public record CwRequest(
            @NotBlank @Size(max = 32) String targetType,
            @NotNull Long targetId,
            @Size(max = 10) List<@Size(max = 32) String> cwTags,
            @Size(max = 300) String summaryNote
    ) {}

    public record CreateSeriesRequest(
            @NotBlank @Size(max = 160) String title,
            @Size(max = 1000) String description,
            @Size(max = 24) String visibility,
            @Size(max = 24) String status
    ) {}

    public record AddSeriesItemRequest(
            @Size(max = 24) String itemType,
            @NotNull Long itemId,
            @Size(max = 80) String chapterLabel,
            Integer sortOrder
    ) {}

    public record TierRequest(@NotBlank @Size(max = 24) String tier) {}
}
