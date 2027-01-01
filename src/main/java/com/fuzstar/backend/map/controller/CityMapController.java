package com.fuzstar.backend.map.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.map.dto.CityMapDtos.ConventionCityCluster;
import com.fuzstar.backend.map.dto.CityMapDtos.MyMapSettingResponse;
import com.fuzstar.backend.map.dto.CityMapDtos.UpdateMyMapSettingRequest;
import com.fuzstar.backend.map.dto.CityMapDtos.UserCityBubble;
import com.fuzstar.backend.map.dto.CityMapDtos.UserCityMemberPage;
import com.fuzstar.backend.map.service.CityMapService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Tag(name = "City Maps", description = "City-level convention map and restricted opt-in friend-finding map")
public class CityMapController {

    private static final String NO_CRAWL_HEADER = "noindex, nofollow, noarchive, noai, noimageai";
    private final CityMapService cityMapService;

    public CityMapController(CityMapService cityMapService) {
        this.cityMapService = cityMapService;
    }

    @GetMapping("/api/v1/conventions/map")
    @Operation(summary = "List city-level convention clusters (no exact venue coordinates)")
    @RateLimit(configKey = "ratelimit.default_per_minute", scope = RateLimit.Scope.USER_OR_IP)
    public ApiResponse<List<ConventionCityCluster>> conventionMap(
            @RequestParam(required = false) String countryCode,
            @RequestParam(required = false) String provinceCode,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "false") boolean upcomingOnly,
            HttpServletResponse response
    ) {
        response.setHeader("X-Robots-Tag", "noai, noimageai");
        return ApiResponse.ok(cityMapService.getConventionMap(countryCode, provinceCode, status, upcomingOnly));
    }

    @GetMapping("/api/v1/community/map/users")
    @Operation(summary = "List city-level opt-in member count bubbles (authenticated, anti-scraping)")
    @RateLimit(configKey = "ratelimit.default_per_minute", scope = RateLimit.Scope.USER_OR_IP)
    public ApiResponse<List<UserCityBubble>> userMapBubbles(
            @RequestParam(required = false) String countryCode,
            @RequestParam(required = false) String provinceCode,
            HttpServletResponse response
    ) {
        response.setHeader("X-Robots-Tag", NO_CRAWL_HEADER);
        return ApiResponse.ok(cityMapService.getUserMapCityBubbles(countryCode, provinceCode));
    }

    @GetMapping("/api/v1/community/map/users/cities/{cityCode}")
    @Operation(summary = "Paginated opt-in friend-finding cards for one city (authenticated, strict anti-scraping)")
    @RateLimit(configKey = "ratelimit.default_per_minute", scope = RateLimit.Scope.USER_OR_IP)
    public ApiResponse<UserCityMemberPage> cityMembers(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable String cityCode,
            @RequestParam(required = false) String tag,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            HttpServletResponse response
    ) {
        response.setHeader("X-Robots-Tag", NO_CRAWL_HEADER);
        return ApiResponse.ok(cityMapService.listCityMembers(principal.userId(), cityCode, tag, page, size));
    }

    @GetMapping("/api/v1/community/map/me")
    @Operation(summary = "Get current user's map opt-in setting and safety notice")
    @RateLimit(configKey = "ratelimit.default_per_minute", scope = RateLimit.Scope.USER_OR_IP)
    public ApiResponse<MyMapSettingResponse> myMapSetting(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(cityMapService.getMyMapSetting(principal.userId()));
    }

    @PutMapping("/api/v1/community/map/me")
    @Operation(summary = "Update current user's map opt-in setting (default OFF for everyone including minors)")
    @RateLimit(configKey = "ratelimit.default_per_minute", scope = RateLimit.Scope.USER_OR_IP)
    public ApiResponse<MyMapSettingResponse> updateMyMapSetting(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody UpdateMyMapSettingRequest req
    ) {
        return ApiResponse.ok(cityMapService.updateMyMapSetting(principal.userId(), req));
    }
}
