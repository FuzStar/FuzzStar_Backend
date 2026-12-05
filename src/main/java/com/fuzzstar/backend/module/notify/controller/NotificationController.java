package com.fuzzstar.backend.module.notify.controller;

import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.MediaProperties;
import com.fuzzstar.backend.module.notify.service.NotificationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;
    private final MediaProperties mediaProps;

    public NotificationController(NotificationService notificationService, MediaProperties mediaProps) {
        this.notificationService = notificationService;
        this.mediaProps = mediaProps;
    }

    /** cursor=0 从最新开始；unread=true 只看未读 */
    @GetMapping
    public ApiResult<List<NotificationService.NotificationView>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "false") boolean unread,
            @RequestParam(defaultValue = "0") long cursor) {
        return ApiResult.ok(notificationService.list(currentUserId(jwt), unread,
                cursor, mediaProps.feedSize()));
    }

    @GetMapping("/unread-count")
    public ApiResult<Long> unreadCount(@AuthenticationPrincipal Jwt jwt) {
        return ApiResult.ok(notificationService.unreadCount(currentUserId(jwt)));
    }

    @PostMapping("/{id}/read")
    public ApiResult<Void> markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        notificationService.markRead(currentUserId(jwt), id);
        return ApiResult.ok();
    }

    @PostMapping("/read-all")
    public ApiResult<Void> markAllRead(@AuthenticationPrincipal Jwt jwt) {
        notificationService.markAllRead(currentUserId(jwt));
        return ApiResult.ok();
    }

    private long currentUserId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "令牌主体无效");
        }
    }
}
