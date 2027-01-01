package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.dpop.DpopProofService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth & Sessions")
public class AuthController {

    private final AuthService authService;
    private final EmailOtpService emailOtpService;
    private final DynamicConfigService configService;
    private final RefreshTokenService refreshTokenService;
    private final RefreshCookieCipher cookieCipher;
    private final DpopProofService dpopProofService;

    public AuthController(AuthService authService,
                          EmailOtpService emailOtpService,
                          DynamicConfigService configService,
                          RefreshTokenService refreshTokenService,
                          RefreshCookieCipher cookieCipher,
                          DpopProofService dpopProofService) {
        this.authService = authService;
        this.emailOtpService = emailOtpService;
        this.configService = configService;
        this.refreshTokenService = refreshTokenService;
        this.cookieCipher = cookieCipher;
        this.dpopProofService = dpopProofService;
    }

    @PostMapping("/otp/send")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Send Email OTP (REGISTER, LOGIN, DELETE_ACCOUNT, UNBAN_VERIFY, PASSWORD_RESET)")
    public ApiResponse<Void> sendOtp(@Valid @RequestBody SendOtpRequest req) {
        emailOtpService.sendOtp(req.email(), req.purpose());
        return ApiResponse.ok();
    }

    @PostMapping("/register")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Register a new account with Email OTP and optional dynamic invite code")
    public ApiResponse<AuthService.TokenPairResponse> register(
            @Valid @RequestBody RegisterRequest req,
            @RequestHeader(value = "User-Agent", required = false) String userAgent,
            @RequestHeader(value = "DPoP", required = false) String dpopHeader,
            HttpServletRequest request,
            HttpServletResponse response) {
        String dpopJkt = resolveDpopJkt(dpopHeader, request);
        AuthService.TokenPairResponse pair = (dpopJkt == null)
                ? authService.register(req.username(), req.nickname(), req.email(), req.password(), req.otpCode(), req.inviteCode(), userAgent)
                : authService.withDpop(dpopJkt, () -> authService.register(
                        req.username(), req.nickname(), req.email(), req.password(), req.otpCode(), req.inviteCode(), userAgent));
        maybeWriteRefreshCookie(response, pair.refreshToken());
        return ApiResponse.ok(pair);
    }

    public ApiResponse<AuthService.TokenPairResponse> login(PasswordLoginRequest req,
                                                            String userAgent,
                                                            HttpServletResponse response) {
        return login(req, userAgent, null, null, response);
    }

    @PostMapping("/login")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Login with username/email + password")
    public ApiResponse<AuthService.TokenPairResponse> login(
            @Valid @RequestBody PasswordLoginRequest req,
            @RequestHeader(value = "User-Agent", required = false) String userAgent,
            @RequestHeader(value = "DPoP", required = false) String dpopHeader,
            HttpServletRequest request,
            HttpServletResponse response) {
        String dpopJkt = resolveDpopJkt(dpopHeader, request);
        AuthService.TokenPairResponse pair = (dpopJkt == null)
                ? authService.loginWithPassword(req.identifier(), req.password(), userAgent)
                : authService.withDpop(dpopJkt, () -> authService.loginWithPassword(req.identifier(), req.password(), userAgent));
        if (!pair.mfaRequired()) {
            maybeWriteRefreshCookie(response, pair.refreshToken());
        }
        return ApiResponse.ok(pair);
    }

    @PostMapping("/login/mfa")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Complete login with TOTP code or 25-character emergency recovery code")
    public ApiResponse<AuthService.TokenPairResponse> loginMfa(
            @Valid @RequestBody MfaLoginRequest req,
            @RequestHeader(value = "User-Agent", required = false) String userAgent,
            @RequestHeader(value = "DPoP", required = false) String dpopHeader,
            HttpServletRequest request,
            HttpServletResponse response) {
        String dpopJkt = resolveDpopJkt(dpopHeader, request);
        AuthService.TokenPairResponse pair = (dpopJkt == null)
                ? authService.completeMfaLogin(req.challengeToken(), req.code(), userAgent)
                : authService.withDpop(dpopJkt, () -> authService.completeMfaLogin(req.challengeToken(), req.code(), userAgent));
        maybeWriteRefreshCookie(response, pair.refreshToken());
        return ApiResponse.ok(pair);
    }

    @PostMapping("/login/otp")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Passwordless login with Email OTP")
    public ApiResponse<AuthService.TokenPairResponse> loginOtp(
            @Valid @RequestBody OtpLoginRequest req,
            @RequestHeader(value = "User-Agent", required = false) String userAgent,
            @RequestHeader(value = "DPoP", required = false) String dpopHeader,
            HttpServletRequest request,
            HttpServletResponse response) {
        String dpopJkt = resolveDpopJkt(dpopHeader, request);
        AuthService.TokenPairResponse pair = (dpopJkt == null)
                ? authService.loginWithOtp(req.email(), req.otpCode(), userAgent)
                : authService.withDpop(dpopJkt, () -> authService.loginWithOtp(req.email(), req.otpCode(), userAgent));
        maybeWriteRefreshCookie(response, pair.refreshToken());
        return ApiResponse.ok(pair);
    }

    public ApiResponse<AuthService.TokenPairResponse> refresh(RefreshRequest req,
                                                              String userAgent,
                                                              HttpServletRequest request,
                                                              HttpServletResponse response) {
        return refresh(req, userAgent, null, request, response);
    }

    @PostMapping("/refresh")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Rotate refresh token (replay of old token revokes entire session family)")
    public ApiResponse<AuthService.TokenPairResponse> refresh(
            @Valid @RequestBody(required = false) RefreshRequest req,
            @RequestHeader(value = "User-Agent", required = false) String userAgent,
            @RequestHeader(value = "DPoP", required = false) String dpopHeader,
            HttpServletRequest request,
            HttpServletResponse response) {
        String bodyToken = req == null ? null : req.refreshToken();
        boolean hasBodyToken = bodyToken != null && !bodyToken.isBlank();
        String token;
        if (hasBodyToken) {
            token = bodyToken;
        } else {
            token = readRefreshCookie(request);
            if (token != null && !token.isBlank()) {
                assertAllowedCookieOrigin(request);
            }
        }
        String dpopJkt = resolveDpopJkt(dpopHeader, request);
        AuthService.TokenPairResponse pair = (dpopJkt == null)
                ? authService.refresh(token, userAgent)
                : authService.refresh(token, userAgent, dpopJkt);
        maybeWriteRefreshCookie(response, pair.refreshToken());
        return ApiResponse.ok(pair);
    }

    private String resolveDpopJkt(String dpopHeader, HttpServletRequest request) {
        if (dpopProofService == null) {
            return null;
        }
        String mode = dpopProofService.resolveMode();
        if ("DISABLED".equalsIgnoreCase(mode)) {
            return null;
        }
        boolean hasProof = dpopHeader != null && !dpopHeader.isBlank();
        if (!hasProof && !"REQUIRED".equalsIgnoreCase(mode)) {
            return null;
        }
        return dpopProofService.verifyProofAndExtractJkt(
                dpopHeader, request.getMethod(), request.getRequestURI(), null);
    }

    @PostMapping("/logout")
    @Operation(summary = "Logout current session or all devices")
    public ApiResponse<Void> logout(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody(required = false) LogoutRequest req,
            HttpServletRequest request,
            HttpServletResponse response) {
        String bodyToken = req == null ? null : req.refreshToken();
        boolean hasBodyToken = bodyToken != null && !bodyToken.isBlank();
        String refreshToken;
        if (hasBodyToken) {
            refreshToken = bodyToken;
        } else {
            refreshToken = readRefreshCookie(request);
            if (refreshToken != null && !refreshToken.isBlank()) {
                assertAllowedCookieOrigin(request);
            }
        }
        authService.logout(principal, refreshToken, req != null && Boolean.TRUE.equals(req.allDevices()));
        clearRefreshCookie(response);
        return ApiResponse.ok();
    }

    @GetMapping("/sessions")
    @Operation(summary = "List active session families")
    public ApiResponse<List<String>> sessions(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(authService.listActiveSessions(principal.userId()));
    }

    @GetMapping("/sessions/details")
    @Operation(summary = "List active online devices with device label and last active time")
    public ApiResponse<List<Map<String, String>>> sessionDetails(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(refreshTokenService.listSessionDetails(principal.userId()));
    }

    @DeleteMapping("/sessions/{familyId}")
    @Operation(summary = "Revoke a specific session family")
    public ApiResponse<Void> revokeSession(@AuthenticationPrincipal AuthPrincipal principal,
                                           @PathVariable String familyId) {
        authService.revokeSession(principal.userId(), familyId);
        return ApiResponse.ok();
    }

    @DeleteMapping("/sessions/others")
    @Operation(summary = "Revoke all active sessions except the specified current session family")
    public ApiResponse<Map<String, Object>> revokeOtherSessions(@AuthenticationPrincipal AuthPrincipal principal,
                                                                @RequestParam String keepFamilyId) {
        int revoked = refreshTokenService.revokeOtherFamilies(principal.userId(), keepFamilyId);
        return ApiResponse.ok(Map.of("revokedCount", revoked, "keptFamilyId", keepFamilyId));
    }

    @PostMapping("/password/change")
    @Operation(summary = "Change password (invalidates all active sessions)")
    public ApiResponse<Void> changePassword(@Valid @RequestBody ChangePasswordRequest req,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        authService.changePassword(principal.userId(), req.currentPassword(), req.newPassword());
        return ApiResponse.ok();
    }

    @PostMapping("/password/reset")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Reset forgotten password via Email OTP (invalidates all sessions)")
    public ApiResponse<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest req) {
        authService.resetPasswordByOtp(req.email(), req.otpCode(), req.newPassword());
        return ApiResponse.ok();
    }

    private void maybeWriteRefreshCookie(HttpServletResponse response, String refreshToken) {
        if (!"COOKIE_AND_BODY".equalsIgnoreCase(configService.getString("auth.refresh.transport_mode"))) {
            return;
        }
        String sameSite = cookieSameSite();
        ResponseCookie cookie = ResponseCookie.from(cookieName(), cookieCipher.encrypt(refreshToken))
                .httpOnly(true)
                .secure(cookieSecure(sameSite))
                .sameSite(sameSite)
                .path("/api/v1/auth")
                .maxAge(Duration.ofSeconds(configService.getLong("auth.jwt.refresh_ttl_seconds")))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void clearRefreshCookie(HttpServletResponse response) {
        String sameSite = cookieSameSite();
        ResponseCookie cookie = ResponseCookie.from(cookieName(), "")
                .httpOnly(true)
                .secure(cookieSecure(sameSite))
                .sameSite(sameSite)
                .path("/api/v1/auth")
                .maxAge(0)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private String readRefreshCookie(HttpServletRequest request) {
        Cookie[] cookies = request == null ? null : request.getCookies();
        if (cookies == null) {
            return null;
        }
        String name = cookieName();
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookieCipher.decryptOrNull(cookie.getValue());
            }
        }
        return null;
    }

    /**
     * CSRF defense-in-depth for cookie-authenticated auth endpoints (/refresh, /logout) when
     * global CSRF is disabled for stateless APIs and SameSite=None is used for cross-TLD SPAs.
     */
    private void assertAllowedCookieOrigin(HttpServletRequest request) {
        if (request == null) {
            return;
        }
        List<String> allowedOrigins = configService.getCsvList("auth.cors.allowed_origins");
        if (allowedOrigins == null || allowedOrigins.isEmpty()) {
            return;
        }
        String origin = normalizeOrigin(request.getHeader("Origin"));
        if (origin == null) {
            origin = extractOriginFromReferer(request.getHeader("Referer"));
        }
        if (origin != null) {
            String candidate = origin;
            boolean permitted = allowedOrigins.stream()
                    .map(AuthController::normalizeOrigin)
                    .anyMatch(allowed -> allowed != null && allowed.equals(candidate));
            if (!permitted) {
                throw new com.fuzstar.backend.common.exception.BusinessException(
                        com.fuzstar.backend.common.api.ErrorCode.FORBIDDEN,
                        "Untrusted origin for cookie-authenticated request");
            }
            return;
        }
        if ("None".equalsIgnoreCase(cookieSameSite())) {
            throw new com.fuzstar.backend.common.exception.BusinessException(
                    com.fuzstar.backend.common.api.ErrorCode.FORBIDDEN,
                    "Origin header required for cross-site cookie-authenticated request");
        }
    }

    private static String normalizeOrigin(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim().toLowerCase(java.util.Locale.ROOT);
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String extractOriginFromReferer(String referer) {
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            java.net.URI uri = java.net.URI.create(referer.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            int port = uri.getPort();
            boolean defaultPort = port == -1
                    || ("http".equalsIgnoreCase(uri.getScheme()) && port == 80)
                    || ("https".equalsIgnoreCase(uri.getScheme()) && port == 443);
            return normalizeOrigin(uri.getScheme() + "://" + uri.getHost() + (defaultPort ? "" : ":" + port));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String cookieName() {
        String raw = configService.getString("auth.refresh.cookie_name");
        if (raw != null && raw.matches("^[A-Za-z0-9_-]{1,64}$")) {
            return raw;
        }
        return "fs_refresh_token";
    }

    private String cookieSameSite() {
        String raw = configService.getString("auth.refresh.cookie_same_site");
        if ("Strict".equalsIgnoreCase(raw)) return "Strict";
        if ("Lax".equalsIgnoreCase(raw)) return "Lax";
        if ("None".equalsIgnoreCase(raw)) return "None";
        return "Lax";
    }

    private boolean cookieSecure(String sameSite) {
        return configService.getBoolean("auth.refresh.cookie_secure") || "None".equals(sameSite);
    }

    public record SendOtpRequest(
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Pattern(regexp = "REGISTER|LOGIN|DELETE_ACCOUNT|UNBAN_VERIFY|PASSWORD_RESET") String purpose
    ) {}

    public record RegisterRequest(
            @NotBlank @Pattern(regexp = "^[a-zA-Z0-9_]{3,32}$") String username,
            @Size(max = 64) String nickname,
            @NotBlank @Email @Size(max = 160) String email,
            @NotBlank @Size(max = 256) String password,
            @NotBlank @Size(max = 16) String otpCode,
            @Size(max = 128) String inviteCode
    ) {}

    public record PasswordLoginRequest(@NotBlank @Size(max = 160) String identifier,
                                       @NotBlank @Size(max = 256) String password) {}
    public record MfaLoginRequest(@NotBlank @Size(max = 256) String challengeToken,
                                  @NotBlank @Size(max = 64) String code) {}
    public record OtpLoginRequest(@NotBlank @Email @Size(max = 160) String email,
                                  @NotBlank @Size(max = 16) String otpCode) {}
    public record RefreshRequest(@Size(max = 512) String refreshToken) {}
    public record LogoutRequest(@Size(max = 512) String refreshToken, Boolean allDevices) {}
    public record ChangePasswordRequest(@NotBlank @Size(max = 256) String currentPassword,
                                        @NotBlank @Size(max = 256) String newPassword) {}
    public record ResetPasswordRequest(@NotBlank @Email @Size(max = 160) String email,
                                       @NotBlank @Size(max = 16) String otpCode,
                                       @NotBlank @Size(max = 256) String newPassword) {}
}
