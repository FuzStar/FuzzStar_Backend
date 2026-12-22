package com.fuzstar.backend.security.webauthn;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.auth.AuthService;
import com.fuzstar.backend.security.webauthn.model.UserWebauthnCredential;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth/passkeys")
@Tag(name = "Passkey / WebAuthn (FIDO2)")
public class WebAuthnController {

    private final WebAuthnService webAuthnService;

    public WebAuthnController(WebAuthnService webAuthnService) {
        this.webAuthnService = webAuthnService;
    }

    @GetMapping
    public ApiResponse<List<UserWebauthnCredential>> list(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(webAuthnService.listForUser(principal.userId()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        webAuthnService.deleteForUser(principal.userId(), id);
        return ApiResponse.ok();
    }

    @PostMapping("/register/options")
    @Operation(summary = "Issue WebAuthn registration challenge & RP metadata")
    public ApiResponse<Map<String, Object>> registerOptions(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(webAuthnService.createRegistrationOptions(principal.userId(), principal.username()));
    }

    @PostMapping("/register/verify")
    @Operation(summary = "Verify challenge and bind a Passkey/FIDO2 public key")
    public ApiResponse<UserWebauthnCredential> registerVerify(@Valid @RequestBody RegisterVerifyRequest req,
                                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(webAuthnService.verifyAndStoreRegistration(
                principal.userId(), req.challenge(), req.credentialId(),
                req.publicKeySpkiB64(), req.algorithm(), req.label()));
    }

    @PostMapping("/login/options")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Issue WebAuthn passwordless login challenge")
    public ApiResponse<Map<String, Object>> loginOptions(@RequestBody(required = false) LoginOptionsRequest req) {
        return ApiResponse.ok(webAuthnService.createLoginOptions(req == null ? null : req.identifier()));
    }

    @PostMapping("/login/verify")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Verify signed WebAuthn assertion and issue session tokens")
    public ApiResponse<AuthService.TokenPairResponse> loginVerify(
            @Valid @RequestBody LoginVerifyRequest req,
            @RequestHeader(value = "User-Agent", required = false) String userAgent) {
        return ApiResponse.ok(webAuthnService.verifyLoginAssertion(
                req.credentialId(), req.clientDataJsonB64(), req.authenticatorDataB64(),
                req.signatureB64(), userAgent));
    }

    public record RegisterVerifyRequest(
            @NotBlank String challenge,
            @NotBlank String credentialId,
            @NotBlank String publicKeySpkiB64,
            String algorithm,
            String label
    ) {}

    public record LoginOptionsRequest(String identifier) {}

    public record LoginVerifyRequest(
            @NotBlank String credentialId,
            @NotBlank String clientDataJsonB64,
            @NotBlank String authenticatorDataB64,
            @NotBlank String signatureB64,
            long signCount
    ) {}
}
