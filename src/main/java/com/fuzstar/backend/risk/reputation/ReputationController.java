package com.fuzstar.backend.risk.reputation;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Reputation Ladder & Reporter Credibility")
public class ReputationController {

    private final ReputationAndCredibilityService service;

    public ReputationController(ReputationAndCredibilityService service) {
        this.service = service;
    }

    @GetMapping("/reputation/me")
    @Operation(summary = "Get my current reputation score and ladder tier")
    public ApiResponse<Map<String, Object>> myReputation(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.getUserReputation(principal.userId()));
    }

    @PostMapping("/admin/reputation/{userId}/adjust")
    @PreAuthorize("@rbac.hasPerm('risk:manage')")
    @Operation(summary = "Admin: adjust a user's reputation score")
    public ApiResponse<Map<String, Object>> adjust(@PathVariable Long userId, @Valid @RequestBody AdjustRequest req) {
        return ApiResponse.ok(service.adjustReputation(userId, req.delta(), req.reason()));
    }

    @PostMapping("/admin/moderation/reporters/{userId}/outcome")
    @PreAuthorize("@rbac.hasPerm('moderation:review')")
    @Operation(summary = "Admin/Mod: record report outcome to update reporter credibility and prevent abuse")
    public ApiResponse<Map<String, Object>> outcome(@PathVariable Long userId, @Valid @RequestBody OutcomeRequest req) {
        return ApiResponse.ok(service.recordReportOutcome(userId, Boolean.TRUE.equals(req.valid())));
    }

    public record AdjustRequest(@NotNull Integer delta, @Size(max = 200) String reason) {}
    public record OutcomeRequest(@NotNull Boolean valid) {}
}
