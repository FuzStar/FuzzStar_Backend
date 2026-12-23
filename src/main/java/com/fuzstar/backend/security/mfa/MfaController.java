package com.fuzstar.backend.security.mfa;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "MFA (TOTP 2FA) & 25-Char Emergency Recovery Codes")
public class MfaController {

    private final MfaService mfaService;
    private final RecoveryCodeService recoveryCodeService;
    @Autowired(required = false)
    private UserMapper userMapper;
    @Autowired(required = false)
    private PasswordEncoder passwordEncoder;
    @Autowired(required = false)
    private DynamicConfigService configService;

    public MfaController(MfaService mfaService, RecoveryCodeService recoveryCodeService) {
        this.mfaService = mfaService;
        this.recoveryCodeService = recoveryCodeService;
    }

    @GetMapping("/mfa/status")
    public ApiResponse<Map<String, Object>> status(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(mfaService.status(principal.userId()));
    }

    @PostMapping("/mfa/totp/setup")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Generate a new TOTP secret and otpauth:// URI")
    public ApiResponse<Map<String, Object>> setup(@Valid @RequestBody(required = false) StepUpRequest req,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        if (mfaService.isTotpEnabled(principal.userId())) {
            // Rebinding an existing authenticator must never be possible with a bearer token alone.
            requireStepUp(principal, req);
        }
        return ApiResponse.ok(mfaService.setupTotp(principal.userId(), principal.username()));
    }

    @PostMapping("/mfa/totp/enable")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Verify TOTP code, enable 2FA, and issue 25-character emergency recovery codes")
    public ApiResponse<Map<String, Object>> enable(@Valid @RequestBody CodeRequest req,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(mfaService.enableTotp(principal.userId(), req.code()));
    }

    @PostMapping("/mfa/totp/disable")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Disable TOTP 2FA using a TOTP code or 25-character emergency recovery code")
    public ApiResponse<Void> disable(@Valid @RequestBody CodeRequest req,
                                     @AuthenticationPrincipal AuthPrincipal principal) {
        mfaService.disableTotp(principal.userId(), req.code());
        return ApiResponse.ok();
    }

    @PostMapping("/recovery-codes/regenerate")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Generate a fresh batch of 25-character emergency recovery codes (supports step-up verification)")
    public ApiResponse<List<String>> regenerateRecoveryCodes(
            @Valid @RequestBody(required = false) StepUpRequest req,
            @AuthenticationPrincipal AuthPrincipal principal) {
        boolean stepUpRequired = configService == null || configService.getBoolean("auth.step_up.enabled");
        if (stepUpRequired) {
            requireStepUp(principal, req);
        }
        return ApiResponse.ok(recoveryCodeService.regenerateBatch(principal.userId()));
    }

    private void requireStepUp(AuthPrincipal principal, StepUpRequest req) {
        boolean verified = false;
        if (req != null && req.totpCode() != null && !req.totpCode().isBlank()) {
            verified = mfaService.verifyLoginCode(principal.userId(), req.totpCode());
        }
        if (!verified && req != null && req.password() != null && !req.password().isBlank()
                && userMapper != null && passwordEncoder != null) {
            User u = userMapper.selectById(principal.userId());
            verified = u != null && u.getPasswordHash() != null
                    && passwordEncoder.matches(req.password(), u.getPasswordHash());
        }
        if (!verified) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS,
                    "Step-up verification required (password or TOTP/recovery code)");
        }
    }

    @GetMapping("/recovery-codes/status")
    @Operation(summary = "Get unused count and masked hints for emergency recovery codes")
    public ApiResponse<Map<String, Object>> recoveryCodeStatus(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(recoveryCodeService.status(principal.userId()));
    }

    @PostMapping("/recovery-codes/verify")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Verify and consume a single-use 25-character emergency recovery code")
    public ApiResponse<Map<String, Boolean>> verifyRecoveryCode(@Valid @RequestBody CodeRequest req,
                                                                @AuthenticationPrincipal AuthPrincipal principal) {
        boolean ok = recoveryCodeService.verifyAndConsume(principal.userId(), req.code());
        if (!ok) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Invalid or already used recovery code");
        }
        return ApiResponse.ok(Map.of("verified", true));
    }

    public record CodeRequest(@NotBlank @Size(max = 64) String code) {}
    public record StepUpRequest(@Size(max = 128) String password, @Size(max = 64) String totpCode) {}
}
