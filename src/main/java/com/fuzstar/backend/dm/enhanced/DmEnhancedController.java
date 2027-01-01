package com.fuzstar.backend.dm.enhanced;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/dm")
@Tag(name = "Direct Messages Enhancements (SSE & Internal Cards)")
public class DmEnhancedController {

    private final DmSseHub sseHub;
    private final DmEnhancedService enhancedService;

    public DmEnhancedController(DmSseHub sseHub, DmEnhancedService enhancedService) {
        this.sseHub = sseHub;
        this.enhancedService = enhancedService;
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Subscribe to real-time DM SSE events for the current user")
    public SseEmitter stream(@AuthenticationPrincipal AuthPrincipal principal) {
        return sseHub.subscribe(principal.userId());
    }

    @GetMapping("/capabilities")
    @Operation(summary = "Get configured DM capabilities and allowed icebreaker card types")
    public ApiResponse<Map<String, Object>> capabilities() {
        return ApiResponse.ok(enhancedService.getCapabilities());
    }
}
