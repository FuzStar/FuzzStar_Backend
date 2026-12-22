package com.fuzstar.backend.social.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.model.Notification;
import com.fuzstar.backend.social.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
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
    public ApiResponse<Void> markRead(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        notificationService.markRead(id, principal.userId());
        return ApiResponse.ok();
    }

    @PostMapping("/read-all")
    public ApiResponse<Map<String, Integer>> markAllRead(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(Map.of("updated", notificationService.markAllRead(principal.userId())));
    }
}
