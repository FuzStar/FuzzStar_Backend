package com.fuzstar.backend.security.mfa;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "MFA (TOTP 2FA) & 25-Char Emergency Recovery Codes")
public class MfaController {

    private final MfaService mfaService;
    private final RecoveryCodeService recoveryCodeService;

    public MfaController(MfaService mfaService, RecoveryCodeService recoveryCodeService) {
        this.mfaService = mfaService;
        this.recoveryCodeService = recoveryCodeService;
    }

    @GetMapping("/mfa/status")
    public ApiResponse<Map<String, Object>> status(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(mfaService.status(principal.userId()));
    }

    @PostMapping("/mfa/totp/setup")
    @Operation(summary = "Generate a new TOTP secret and otpauth:// URI")
    public ApiResponse<Map<String, Object>> setup(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(mfaService.setupTotp(principal.userId(), principal.username()));
    }

    @PostMapping("/mfa/totp/enable")
    @Operation(summary = "Verify TOTP code, enable 2FA, and issue 25-character emergency recovery codes")
    public ApiResponse<Map<String, Object>> enable(@Valid @RequestBody CodeRequest req,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(mfaService.enableTotp(principal.userId(), req.code()));
    }

    @PostMapping("/mfa/totp/disable")
    @Operation(summary = "Disable TOTP 2FA using a TOTP code or 25-character emergency recovery code")
    public ApiResponse<Void> disable(@Valid @RequestBody CodeRequest req,
                                     @AuthenticationPrincipal AuthPrincipal principal) {
        mfaService.disableTotp(principal.userId(), req.code());
        return ApiResponse.ok();
    }

    @PostMapping("/recovery-codes/regenerate")
    @Operation(summary = "Generate a fresh batch of 25-character emergency recovery codes (invalidates previous codes)")
    public ApiResponse<List<String>> regenerateRecoveryCodes(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(recoveryCodeService.regenerateBatch(principal.userId()));
    }

    @GetMapping("/recovery-codes/status")
    @Operation(summary = "Get unused count and masked hints for emergency recovery codes")
    public ApiResponse<Map<String, Object>> recoveryCodeStatus(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(recoveryCodeService.status(principal.userId()));
    }

    @PostMapping("/recovery-codes/verify")
    @Operation(summary = "Verify and consume a single-use 25-character emergency recovery code")
    public ApiResponse<Map<String, Boolean>> verifyRecoveryCode(@Valid @RequestBody CodeRequest req,
                                                                @AuthenticationPrincipal AuthPrincipal principal) {
        boolean ok = recoveryCodeService.verifyAndConsume(principal.userId(), req.code());
        if (!ok) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Invalid or already used recovery code");
        }
        return ApiResponse.ok(Map.of("verified", true));
    }

    public record CodeRequest(@NotBlank String code) {}
}
