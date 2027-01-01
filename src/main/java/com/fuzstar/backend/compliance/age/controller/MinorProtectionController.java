package com.fuzstar.backend.compliance.age.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.common.time.AppTimeService;
import com.fuzstar.backend.compliance.age.model.UserAgeProfile;
import com.fuzstar.backend.compliance.age.service.MinorProtectionService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/compliance/minor")
@Tag(name = "Compliance - Minor Protection")
public class MinorProtectionController {

    private final MinorProtectionService service;
    private final AppTimeService appTimeService;

    public MinorProtectionController(MinorProtectionService service, AppTimeService appTimeService) {
        this.service = service;
        this.appTimeService = appTimeService;
    }

    @GetMapping("/status")
    @Operation(summary = "Get current user's age tier, teen mode, and curfew status")
    public ApiResponse<Map<String, Object>> status(@AuthenticationPrincipal AuthPrincipal principal) {
        UserAgeProfile p = service.getProfile(principal.userId());
        return ApiResponse.ok(Map.of(
                "effectiveTier", service.getEffectiveTier(principal.userId()),
                "teenModeEnabled", p != null && Boolean.TRUE.equals(p.getTeenModeEnabled()),
                "locked", p != null && p.getLockedAt() != null,
                "curfewActive", service.isCurfewActive(principal.userId(), appTimeService.businessNowTime())
        ));
    }

    @PostMapping("/declare-birth")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Declare birth year and month (locked after submission)")
    public ApiResponse<Map<String, Object>> declareBirth(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @Valid @RequestBody DeclareBirthRequest req) {
        UserAgeProfile p = service.declareBirthYearMonth(principal.userId(), req.birthYear(), req.birthMonth(), req.proofToken());
        return ApiResponse.ok(Map.of("ageTier", p.getAgeTier(), "source", p.getVerificationSource(), "locked", true));
    }

    @PostMapping("/teen-mode/enable")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Enable teen mode protected by an independent guardian PIN")
    public ApiResponse<Map<String, Object>> enableTeenMode(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @Valid @RequestBody TeenModeRequest req) {
        service.enableTeenMode(principal.userId(), req.guardianPin());
        return ApiResponse.ok(Map.of("teenModeEnabled", true));
    }

    @PostMapping("/teen-mode/disable")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Disable teen mode using the guardian PIN")
    public ApiResponse<Map<String, Object>> disableTeenMode(@AuthenticationPrincipal AuthPrincipal principal,
                                                            @Valid @RequestBody TeenModeRequest req) {
        service.disableTeenMode(principal.userId(), req.guardianPin());
        return ApiResponse.ok(Map.of("teenModeEnabled", false));
    }

    @PostMapping("/admin/{userId}/mark-minor")
    @PreAuthorize("@rbac.hasPerm('minor:review')")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Moderator override to mark an account as MINOR_VERIFIED")
    public ApiResponse<Map<String, Object>> markMinor(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long userId,
                                                      @RequestBody(required = false) MarkMinorRequest req) {
        UserAgeProfile p = service.moderatorMarkMinor(userId, principal.userId(), req == null ? "" : req.reason());
        return ApiResponse.ok(Map.of("userId", userId, "ageTier", p.getAgeTier()));
    }

    public record DeclareBirthRequest(@Min(1900) int birthYear, @Min(1) @Max(12) int birthMonth,
                                      @Size(max = 512) String proofToken) {}
    public record TeenModeRequest(@NotBlank @Pattern(regexp = "^\\d{4,6}$") String guardianPin) {}
    public record MarkMinorRequest(@Size(max = 1000) String reason) {}
}
