package com.fuzstar.backend.security.stepup;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth/step-up")
@Tag(name = "Auth & Sessions")
public class StepUpAuthController {

    private final StepUpAuthService stepUpAuthService;

    public StepUpAuthController(StepUpAuthService stepUpAuthService) {
        this.stepUpAuthService = stepUpAuthService;
    }

    @PostMapping
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.USER_OR_IP)
    @Operation(summary = "Re-authenticate (password or TOTP) to unlock sensitive operations for a short window")
    public ApiResponse<Map<String, Object>> verify(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @Valid @RequestBody StepUpRequest req) {
        return ApiResponse.ok(stepUpAuthService.verifyAndGrant(
                principal.userId(),
                req == null ? null : req.password(),
                req == null ? null : req.totpCode()));
    }

    @GetMapping("/status")
    @Operation(summary = "Check whether current user has an active step-up authentication grant")
    public ApiResponse<Map<String, Object>> status(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(Map.of("active", stepUpAuthService.hasValidStepUp(principal.userId())));
    }

    public record StepUpRequest(@Size(max = 256) String password, @Size(max = 64) String totpCode) {}
}
