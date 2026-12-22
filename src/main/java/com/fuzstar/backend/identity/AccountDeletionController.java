package com.fuzstar.backend.identity;

import com.fuzstar.backend.audit.service.AuditService;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.identity.model.AccountDeletionRequest;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/account/deletion")
@Tag(name = "Account Deletion")
public class AccountDeletionController {

    private final AccountDeletionService deletionService;
    private final ClientIpResolver clientIpResolver;
    private final AuditService auditService;

    public AccountDeletionController(AccountDeletionService deletionService,
                                     ClientIpResolver clientIpResolver,
                                     AuditService auditService) {
        this.deletionService = deletionService;
        this.clientIpResolver = clientIpResolver;
        this.auditService = auditService;
    }

    @GetMapping("/disclaimer")
    @Operation(summary = "Get current deletion disclaimer text, version, and cooling-off days")
    public ApiResponse<Map<String, Object>> disclaimer() {
        return ApiResponse.ok(deletionService.getDisclaimer());
    }

    @PostMapping("/request")
    @Operation(summary = "Request account deletion (enters cooling-off period and revokes all sessions)")
    public ApiResponse<AccountDeletionRequest> request(@Valid @RequestBody RequestDeletionBody body,
                                                       @AuthenticationPrincipal AuthPrincipal principal,
                                                       HttpServletRequest request) {
        AccountDeletionRequest created = deletionService.requestDeletion(
                principal.userId(), body.disclaimerVersion(), body.accepted(),
                body.verifyMethod(), body.credential(), clientIpResolver.resolve(request));
        auditService.record(principal.userId(), "ACCOUNT_DELETION_REQUESTED", "USER",
                String.valueOf(principal.userId()), Map.of("requestId", String.valueOf(created.getId())));
        return ApiResponse.ok(created);
    }

    @PostMapping("/cancel")
    @Operation(summary = "Cancel pending deletion during cooling-off period")
    public ApiResponse<Void> cancel(@Valid @RequestBody CancelDeletionBody body,
                                    @AuthenticationPrincipal AuthPrincipal principal) {
        deletionService.cancelDeletion(principal.userId(), body.verifyMethod(), body.credential());
        auditService.record(principal.userId(), "ACCOUNT_DELETION_CANCELLED", "USER",
                String.valueOf(principal.userId()), Map.of());
        return ApiResponse.ok();
    }

    public record RequestDeletionBody(
            @NotBlank String disclaimerVersion,
            @NotNull Boolean accepted,
            @NotBlank String verifyMethod, // PASSWORD or EMAIL_OTP
            @NotBlank String credential
    ) {}

    public record CancelDeletionBody(
            @NotBlank String verifyMethod,
            @NotBlank String credential
    ) {}
}
