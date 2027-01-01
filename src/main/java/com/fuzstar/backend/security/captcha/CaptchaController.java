package com.fuzstar.backend.security.captcha;

import com.fuzstar.backend.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Exposes public CAPTCHA capabilities only.
 * Actual token verification is consumed atomically inside target business requests via X-Captcha-* headers
 * (enforced by HighRiskEntryGuardInterceptor) to prevent client-side double-consume self-lock or bypass.
 */
@RestController
@RequestMapping("/api/v1/auth/captcha")
@Tag(name = "Unified 5-Provider CAPTCHA SPI")
public class CaptchaController {

    private final CaptchaService service;

    public CaptchaController(CaptchaService service) {
        this.service = service;
    }

    @GetMapping("/capabilities")
    @Operation(summary = "Get active captcha provider, public key, and scene trigger modes")
    public ApiResponse<Map<String, Object>> capabilities() {
        return ApiResponse.ok(service.capabilities());
    }
}
