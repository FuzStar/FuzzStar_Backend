package com.fuzstar.backend.social.preference;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/notifications/preferences")
@Tag(name = "Notification Channel Preferences & DND Quiet Hours")
public class NotificationPreferenceController {

    private final NotificationPreferenceService service;

    public NotificationPreferenceController(NotificationPreferenceService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Get my notification channel toggles, digest mode, and DND quiet hours")
    public ApiResponse<Map<String, Object>> get(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.getMyPreferences(principal.userId()));
    }

    @PutMapping
    @Operation(summary = "Update my notification channel toggles, digest mode, and DND quiet hours")
    public ApiResponse<Map<String, Object>> update(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @Valid @RequestBody PreferenceRequest req) {
        return ApiResponse.ok(service.updatePreferences(principal.userId(),
                req.interactionEnabled(), req.moderationEnabled(), req.dmEnabled(),
                req.systemEnabled(), req.campaignEnabled(),
                req.dndEnabled(), req.dndStartHour(), req.dndEndHour(), req.digestMode()));
    }

    public record PreferenceRequest(
            Boolean interactionEnabled,
            Boolean moderationEnabled,
            Boolean dmEnabled,
            Boolean systemEnabled,
            Boolean campaignEnabled,
            Boolean dndEnabled,
            Integer dndStartHour,
            Integer dndEndHour,
            @Size(max = 16) String digestMode
    ) {}
}
