package com.fuzstar.backend.security.qr;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.auth.AuthService;
import com.fuzstar.backend.security.auth.RefreshCookieCipher;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth/qr")
@Tag(name = "Auth - QR Code Login")
public class QrLoginController {

    private final QrLoginService qrLoginService;
    private final RefreshCookieCipher cookieCipher;
    private final ClientIpResolver clientIpResolver;

    public QrLoginController(QrLoginService qrLoginService,
                             RefreshCookieCipher cookieCipher,
                             ClientIpResolver clientIpResolver) {
        this.qrLoginService = qrLoginService;
        this.cookieCipher = cookieCipher;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/create")
    @RequireFeature(configKey = "feature.qr_login.enabled")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Create a QR code login session (returns qrPayload + PC-only pollSecret + optional confirmCode)")
    public ApiResponse<QrLoginService.CreateQrResponse> create(
            @RequestHeader(value = "User-Agent", required = false) String userAgent,
            HttpServletRequest request) {
        return ApiResponse.ok(qrLoginService.create(userAgent, clientIpResolver.resolve(request)));
    }

    @GetMapping("/{qrId}/status")
    @RequireFeature(configKey = "feature.qr_login.enabled")
    @RateLimit(configKey = "ratelimit.default_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Poll QR code login status (recommended 2s interval)")
    public ApiResponse<Map<String, Object>> status(
            @PathVariable String qrId,
            @RequestHeader(value = "X-QR-Poll-Secret", required = false) String headerSecret,
            @RequestParam(value = "pollSecret", required = false) String querySecret) {
        return ApiResponse.ok(qrLoginService.getStatus(qrId, headerSecret, querySecret));
    }

    @GetMapping(value = "/{qrId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RequireFeature(configKey = "feature.qr_login.enabled")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Subscribe to QR code login status changes via Server-Sent Events (SSE)")
    public SseEmitter events(
            @PathVariable String qrId,
            @RequestHeader(value = "X-QR-Poll-Secret", required = false) String headerSecret,
            @RequestParam(value = "pollSecret", required = false) String querySecret) {
        return qrLoginService.subscribeEvents(qrId, headerSecret, querySecret);
    }

    @PostMapping("/{qrId}/scan")
    @RequireFeature(configKey = "feature.qr_login.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Mark QR code as scanned by the authenticated mobile client")
    public ApiResponse<Map<String, Object>> scan(@PathVariable String qrId,
                                                 @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(qrLoginService.scan(qrId, principal.userId()));
    }

    @PostMapping("/{qrId}/confirm")
    @RequireFeature(configKey = "feature.qr_login.enabled")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Confirm QR code login from mobile (verifies confirmCode and optional step-up)")
    public ApiResponse<Void> confirm(@PathVariable String qrId,
                                     @Valid @RequestBody(required = false) ConfirmRequest req,
                                     @AuthenticationPrincipal AuthPrincipal principal) {
        qrLoginService.confirm(qrId, principal.userId(),
                req == null ? null : req.confirmCode(),
                req == null ? null : req.password(),
                req == null ? null : req.totpCode());
        return ApiResponse.ok();
    }

    @PostMapping("/{qrId}/cancel")
    @RequireFeature(configKey = "feature.qr_login.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Cancel a scanned QR code login from mobile")
    public ApiResponse<Void> cancel(@PathVariable String qrId,
                                    @AuthenticationPrincipal AuthPrincipal principal) {
        qrLoginService.cancel(qrId, principal.userId());
        return ApiResponse.ok();
    }

    @PostMapping("/{qrId}/exchange")
    @RequireFeature(configKey = "feature.qr_login.enabled")
    @RateLimit(configKey = "ratelimit.auth_per_minute", scope = RateLimit.Scope.IP)
    @Operation(summary = "Atomically exchange a confirmed QR session for a PC token pair")
    public ApiResponse<AuthService.TokenPairResponse> exchange(
            @PathVariable String qrId,
            @RequestHeader(value = "X-QR-Poll-Secret", required = false) String headerSecret,
            @Valid @RequestBody(required = false) ExchangeRequest req,
            @RequestHeader(value = "User-Agent", required = false) String userAgent,
            @RequestHeader(value = "DPoP", required = false) String dpopHeader,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthService.TokenPairResponse pair = qrLoginService.exchangeRequest(
                qrId, headerSecret, req == null ? null : req.pollSecret(),
                userAgent, dpopHeader, request.getMethod(), request.getRequestURI());
        QrLoginService.RefreshCookieSpec spec = qrLoginService.resolveRefreshCookieSpec();
        if (response != null && spec != null && pair.refreshToken() != null) {
            ResponseCookie cookie = ResponseCookie.from(spec.name(), cookieCipher.encrypt(pair.refreshToken()))
                    .httpOnly(true)
                    .secure(spec.secure())
                    .sameSite(spec.sameSite())
                    .path("/api/v1/auth")
                    .maxAge(spec.maxAge())
                    .build();
            response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        }
        return ApiResponse.ok(pair);
    }

    public record ConfirmRequest(
            @Size(max = 16) String confirmCode,
            @Size(max = 256) String password,
            @Size(max = 64) String totpCode
    ) {}

    public record ExchangeRequest(@Size(max = 256) String pollSecret) {}
}
