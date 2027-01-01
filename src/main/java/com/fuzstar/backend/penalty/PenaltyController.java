package com.fuzstar.backend.penalty;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.penalty.model.PenaltyAppeal;
import com.fuzstar.backend.penalty.model.UserPenalty;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Penalties & Unban")
public class PenaltyController {

    private final PenaltyService penaltyService;
    private final ClientIpResolver clientIpResolver;

    public PenaltyController(PenaltyService penaltyService, ClientIpResolver clientIpResolver) {
        this.penaltyService = penaltyService;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping("/api/v1/penalties/me")
    @Operation(summary = "List my penalties")
    public ApiResponse<List<UserPenalty>> myPenalties(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(penaltyService.listMyPenalties(principal.userId()));
    }

    @GetMapping("/api/v1/penalties/pledge-template")
    @Operation(summary = "Get current compliance pledge template for PLEDGE unban")
    public ApiResponse<Map<String, String>> pledgeTemplate() {
        return ApiResponse.ok(penaltyService.getPledgeTemplate());
    }

    @PostMapping("/api/v1/penalties/{id}/unban/verify")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Unban via Email OTP verification")
    public ApiResponse<UserPenalty> unbanVerify(@PathVariable Long id,
                                                @Valid @RequestBody VerifyUnbanRequest req,
                                                @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(penaltyService.unbanByVerification(id, principal.userId(), req.otpCode()));
    }

    @PostMapping("/api/v1/penalties/{id}/unban/password-reset")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Unban via Email OTP + password reset")
    public ApiResponse<UserPenalty> unbanPasswordReset(@PathVariable Long id,
                                                       @Valid @RequestBody PasswordResetUnbanRequest req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(penaltyService.unbanByPasswordReset(id, principal.userId(), req.otpCode(), req.newPassword()));
    }

    @PostMapping("/api/v1/penalties/{id}/unban/pledge")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Unban by signing compliance pledge")
    public ApiResponse<UserPenalty> unbanPledge(@PathVariable Long id,
                                                @Valid @RequestBody PledgeUnbanRequest req,
                                                @AuthenticationPrincipal AuthPrincipal principal,
                                                HttpServletRequest request) {
        return ApiResponse.ok(penaltyService.unbanByPledge(id, principal.userId(),
                req.pledgeVersion(), req.signedText(), clientIpResolver.resolve(request)));
    }

    @PostMapping("/api/v1/penalties/{id}/appeals")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Submit appeal against a penalty")
    public ApiResponse<PenaltyAppeal> submitAppeal(@PathVariable Long id,
                                                   @Valid @RequestBody AppealRequest req,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(penaltyService.submitAppeal(id, principal.userId(), req.content()));
    }

    @PostMapping("/api/v1/admin/penalties")
    @PreAuthorize("@rbac.hasPerm('penalty:manage')")
    @Operation(summary = "Issue a penalty (BAN, MUTE, FORCE_OFFLINE, FEATURE_RESTRICTION)")
    public ApiResponse<UserPenalty> issue(@Valid @RequestBody IssuePenaltyRequest req,
                                          @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(penaltyService.issuePenalty(
                req.userId(), req.penaltyType(), req.restrictedFeatures(), req.unbanMethods(),
                req.reason(), req.evidenceRef(), req.expiresAt(), principal.userId(),
                Boolean.TRUE.equals(req.hideRecentContent())));
    }

    @PostMapping("/api/v1/admin/penalties/{id}/lift")
    @PreAuthorize("@rbac.hasPerm('penalty:manage') and hasRole('ADMIN')")
    @Operation(summary = "Manually lift a penalty")
    public ApiResponse<UserPenalty> lift(@PathVariable Long id,
                                         @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(penaltyService.adminLift(id, principal.userId()));
    }

    @PostMapping("/api/v1/admin/penalties/appeals/{appealId}/review")
    @PreAuthorize("@rbac.hasPerm('penalty:manage')")
    @Operation(summary = "Approve or reject a penalty appeal")
    public ApiResponse<PenaltyAppeal> reviewAppeal(@PathVariable Long appealId,
                                                   @Valid @RequestBody ReviewAppealRequest req,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(penaltyService.reviewAppeal(appealId, req.approve(), req.note(), principal.userId()));
    }

    public record VerifyUnbanRequest(@NotBlank @Size(max = 16) String otpCode) {}
    public record PasswordResetUnbanRequest(@NotBlank @Size(max = 16) String otpCode,
                                            @NotBlank @Size(max = 256) String newPassword) {}
    public record PledgeUnbanRequest(@NotBlank @Size(max = 64) String pledgeVersion,
                                     @NotBlank @Size(max = 2000) String signedText) {}
    public record AppealRequest(@NotBlank @Size(max = 2000) String content) {}
    public record ReviewAppealRequest(@NotNull Boolean approve, @Size(max = 2000) String note) {}
    public record IssuePenaltyRequest(
            @NotNull Long userId,
            @NotBlank @Size(max = 64) String penaltyType,
            @Size(max = 20) List<String> restrictedFeatures,
            @Size(max = 20) List<String> unbanMethods,
            @NotBlank @Size(max = 2000) String reason,
            @Size(max = 500) String evidenceRef,
            OffsetDateTime expiresAt,
            Boolean hideRecentContent
    ) {}
}
