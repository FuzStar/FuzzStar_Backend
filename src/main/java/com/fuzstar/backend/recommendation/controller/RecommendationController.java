package com.fuzstar.backend.recommendation.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.recommendation.model.UserInterestSignal;
import com.fuzstar.backend.recommendation.service.RecommendationEngineService;
import com.fuzstar.backend.recommendation.service.RecommendationEngineService.CandidateItem;
import com.fuzstar.backend.recommendation.service.RecommendationEngineService.ScoredCandidate;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/feed/recommendations")
@Tag(name = "Pluggable Recommendation Engine SPI")
public class RecommendationController {

    private final RecommendationEngineService service;

    public RecommendationController(RecommendationEngineService service) {
        this.service = service;
    }

    @GetMapping("/capabilities")
    @Operation(summary = "Get current recommendation strategy and opt-out settings")
    public ApiResponse<Map<String, Object>> capabilities() {
        return ApiResponse.ok(service.capabilities());
    }

    @GetMapping("/signals")
    @Operation(summary = "List my recorded interest signals")
    public ApiResponse<List<UserInterestSignal>> mySignals(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.listSignals(principal.userId()));
    }

    @PostMapping("/signals")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Record or update an interest signal for ranking")
    public ApiResponse<UserInterestSignal> recordSignal(@AuthenticationPrincipal AuthPrincipal principal,
                                                        @Valid @RequestBody SignalRequest req) {
        return ApiResponse.ok(service.recordSignal(principal.userId(), req.signalType(),
                req.targetKey(), req.weightDelta() == null ? 1.0 : req.weightDelta()));
    }

    @PostMapping("/rank")
    @Operation(summary = "Rank a batch of candidates with the configured strategy and transparent score reasons")
    public ApiResponse<List<ScoredCandidate>> rank(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @Valid @RequestBody RankRequest req) {
        Long uid = principal == null ? null : principal.userId();
        return ApiResponse.ok(service.rankCandidates(uid, Boolean.TRUE.equals(req.optOut()), req.candidates()));
    }

    public record SignalRequest(
            @NotBlank @Size(max = 24) String signalType,
            @NotBlank @Size(max = 120) String targetKey,
            Double weightDelta
    ) {}

    public record RankRequest(Boolean optOut, @Size(max = 200) List<CandidateItem> candidates) {}
}
