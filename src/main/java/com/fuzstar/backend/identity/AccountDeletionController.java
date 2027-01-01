package com.fuzstar.backend.identity;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.identity.model.AccountDeletionRequest;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.stepup.StepUpAuthService;
import org.springframework.beans.factory.annotation.Autowired;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/account/deletion")
@Tag(name = "Account Deletion")
public class AccountDeletionController {

    private final AccountDeletionService deletionService;
    private final ClientIpResolver clientIpResolver;
    private final StepUpAuthService stepUpAuthService;

    public AccountDeletionController(AccountDeletionService deletionService,
                                     ClientIpResolver clientIpResolver,
                                     StepUpAuthService stepUpAuthService) {
        this.deletionService = deletionService;
        this.clientIpResolver = clientIpResolver;
        this.stepUpAuthService = stepUpAuthService;
    }

    @GetMapping("/disclaimer")
    @Operation(summary = "Get current deletion disclaimer text, version, and cooling-off days")
    public ApiResponse<Map<String, Object>> disclaimer() {
        return ApiResponse.ok(deletionService.getDisclaimer());
    }

    @PostMapping("/request")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Request account deletion (enters cooling-off period and revokes all sessions)")
    public ApiResponse<AccountDeletionRequest> request(@Valid @RequestBody RequestDeletionBody body,
                                                       @AuthenticationPrincipal AuthPrincipal principal,
                                                       HttpServletRequest request) {
        if (stepUpAuthService != null) {
            stepUpAuthService.enforceIfConfigured(principal.userId());
        }
        AccountDeletionRequest created = deletionService.requestDeletion(
                principal.userId(), body.disclaimerVersion(), body.accepted(),
                body.verifyMethod(), body.credential(), clientIpResolver.resolve(request));
        return ApiResponse.ok(created);
    }

    @PostMapping("/cancel")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Cancel pending deletion during cooling-off period")
    public ApiResponse<Void> cancel(@Valid @RequestBody CancelDeletionBody body,
                                    @AuthenticationPrincipal AuthPrincipal principal) {
        deletionService.cancelDeletion(principal.userId(), body.verifyMethod(), body.credential());
        return ApiResponse.ok();
    }

    public record RequestDeletionBody(
            @NotBlank @Size(max = 128) String disclaimerVersion,
            @NotNull Boolean accepted,
            @NotBlank @Pattern(regexp = "PASSWORD|EMAIL_OTP") String verifyMethod,
            @NotBlank @Size(max = 256) String credential
    ) {}

    public record CancelDeletionBody(
            @NotBlank @Pattern(regexp = "PASSWORD|EMAIL_OTP") String verifyMethod,
            @NotBlank @Size(max = 256) String credential
    ) {}
}
