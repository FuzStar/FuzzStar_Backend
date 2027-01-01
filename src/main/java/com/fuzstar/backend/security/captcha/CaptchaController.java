package com.fuzstar.backend.security.captcha;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.security.ClientIpResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth/captcha")
@Tag(name = "Unified 5-Provider CAPTCHA SPI")
public class CaptchaController {

    private final CaptchaService service;
    private final ClientIpResolver ipResolver;

    public CaptchaController(CaptchaService service, ClientIpResolver ipResolver) {
        this.service = service;
        this.ipResolver = ipResolver;
    }

    @GetMapping("/capabilities")
    @Operation(summary = "Get active captcha provider, public key, and scene trigger modes")
    public ApiResponse<Map<String, Object>> capabilities() {
        return ApiResponse.ok(service.capabilities());
    }

    @PostMapping("/verify")
    @Operation(summary = "Verify a captcha token/ticket against the active provider")
    public ApiResponse<CaptchaService.CaptchaResult> verify(@RequestBody CaptchaService.CaptchaPayload payload,
                                                            HttpServletRequest request) {
        return ApiResponse.ok(service.verify(payload, ipResolver.resolve(request)));
    }
}
