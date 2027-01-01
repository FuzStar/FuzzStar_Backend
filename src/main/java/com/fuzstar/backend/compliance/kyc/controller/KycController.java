package com.fuzstar.backend.compliance.kyc.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.compliance.kyc.model.UserKycProfile;
import com.fuzstar.backend.compliance.kyc.service.KycVerificationService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/kyc")
@Tag(name = "eKYC Strong Identity Verification (Tencent Cloud)")
public class KycController {

    private final KycVerificationService service;

    public KycController(KycVerificationService service) {
        this.service = service;
    }

    @GetMapping("/capabilities")
    @Operation(summary = "Get active eKYC provider and whether credentials are configured")
    public ApiResponse<Map<String, Object>> capabilities() {
        return ApiResponse.ok(service.capabilities());
    }

    @GetMapping("/me")
    @Operation(summary = "Get my anonymized eKYC verification status")
    public ApiResponse<UserKycProfile> myStatus(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.getMyStatus(principal.userId()));
    }

    @PostMapping("/sessions")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a Tencent Cloud eKYC verification session")
    public ApiResponse<Map<String, Object>> createSession(@AuthenticationPrincipal AuthPrincipal principal,
                                                          @Valid @RequestBody CreateSessionRequest req) {
        return ApiResponse.ok(service.createSession(principal.userId(), req.scene(), req.returnUrl()));
    }

    @PostMapping("/sessions/{bizToken}/complete")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Fetch and finalize Tencent Cloud GetDetectInfoEnhanced verification result")
    public ApiResponse<UserKycProfile> completeSession(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable @Size(max = 160) String bizToken) {
        return ApiResponse.ok(service.completeSession(principal.userId(), bizToken));
    }

    public record CreateSessionRequest(@Size(max = 64) String scene, @Size(max = 500) String returnUrl) {}
}
