package com.fuzstar.backend.social.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.model.Notification;
import com.fuzstar.backend.social.service.NotificationService;
import com.fuzstar.backend.social.service.NotificationSseHub;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications")
public class NotificationController {

    private final NotificationService notificationService;
    private final NotificationSseHub sseHub;
    private final DynamicConfigService configService;

    public NotificationController(NotificationService notificationService,
                                  NotificationSseHub sseHub,
                                  DynamicConfigService configService) {
        this.notificationService = notificationService;
        this.sseHub = sseHub;
        this.configService = configService;
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Subscribe to real-time notification SSE stream")
    public SseEmitter stream(@AuthenticationPrincipal AuthPrincipal principal) {
        if (sseHub == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Notification stream is unavailable");
        }
        if (configService != null && !configService.getBoolean("feature.sse_notifications.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Notification stream is disabled");
        }
        return sseHub.subscribe(principal.userId());
    }

    @GetMapping
    @Operation(summary = "List notifications for current user")
    public ApiResponse<List<Notification>> list(@RequestParam(defaultValue = "false") boolean unreadOnly,
                                                @RequestParam(defaultValue = "30") int limit,
                                                @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(notificationService.listForUser(principal.userId(), unreadOnly, limit));
    }

    @GetMapping("/unread-count")
    public ApiResponse<Map<String, Long>> unreadCount(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(Map.of("unreadCount", notificationService.unreadCount(principal.userId())));
    }

    @PostMapping("/{id}/read")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<Void> markRead(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        notificationService.markRead(id, principal.userId());
        return ApiResponse.ok();
    }

    @PostMapping("/read-all")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<Map<String, Integer>> markAllRead(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(Map.of("updated", notificationService.markAllRead(principal.userId())));
    }
}
