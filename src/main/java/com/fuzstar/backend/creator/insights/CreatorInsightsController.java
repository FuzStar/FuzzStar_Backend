package com.fuzstar.backend.creator.insights;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/creators/insights")
@Tag(name = "Creator Insights Dashboard")
public class CreatorInsightsController {

    private final CreatorInsightsService service;

    public CreatorInsightsController(CreatorInsightsService service) {
        this.service = service;
    }

    @GetMapping("/me")
    @Operation(summary = "Get aggregated creator performance metrics for my account")
    public ApiResponse<Map<String, Object>> myInsights(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.getMyInsights(principal.userId()));
    }
}
