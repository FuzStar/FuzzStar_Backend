package com.fuzstar.backend.map.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.BumpCardResponse;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.FriendMatchResponse;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.FriendPlazaPage;
import com.fuzstar.backend.map.service.FriendPlazaService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/community/map")
@Tag(name = "Friend Plaza & Matching", description = "Opt-in friend-finding plaza, explainable matching, and anti-bump cooldown")
public class FriendPlazaController {

    private static final String NO_CRAWL_HEADER = "noindex, nofollow, noarchive, noai, noimageai";
    private final FriendPlazaService plazaService;

    public FriendPlazaController(FriendPlazaService plazaService) {
        this.plazaService = plazaService;
    }

    @GetMapping("/plaza")
    @Operation(summary = "Browse opted-in friend-finding plaza (authenticated, email-verified, anti-scraping)")
    @RateLimit(configKey = "ratelimit.default_per_minute", scope = RateLimit.Scope.USER_OR_IP)
    public ApiResponse<FriendPlazaPage> plaza(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) String countryCode,
            @RequestParam(required = false) String provinceCode,
            @RequestParam(required = false) String cityCode,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) String species,
            @RequestParam(defaultValue = "LATEST") String sort,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            HttpServletResponse response
    ) {
        response.setHeader("X-Robots-Tag", NO_CRAWL_HEADER);
        return ApiResponse.ok(plazaService.listPlaza(
                principal.userId(), countryCode, provinceCode, cityCode, tag, species, sort, page, size));
    }

    @GetMapping("/matches")
    @Operation(summary = "Explainable friend-finding matches scored by city, tags, species, and shared conventions")
    @RateLimit(configKey = "ratelimit.default_per_minute", scope = RateLimit.Scope.USER_OR_IP)
    public ApiResponse<FriendMatchResponse> matches(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) String cityCode,
            @RequestParam(required = false) String tag,
            @RequestParam(defaultValue = "true") boolean excludeFollowing,
            @RequestParam(defaultValue = "20") int limit,
            HttpServletResponse response
    ) {
        response.setHeader("X-Robots-Tag", NO_CRAWL_HEADER);
        return ApiResponse.ok(plazaService.getMatches(
                principal.userId(), cityCode, tag, excludeFollowing, limit));
    }

    @PostMapping("/me/bump")
    @Operation(summary = "Bump own friend-finding card to top (subject to cooldown)")
    @RateLimit(configKey = "ratelimit.default_per_minute", scope = RateLimit.Scope.USER_OR_IP)
    public ApiResponse<BumpCardResponse> bumpMyCard(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(plazaService.bumpMyCard(principal.userId()));
    }
}
