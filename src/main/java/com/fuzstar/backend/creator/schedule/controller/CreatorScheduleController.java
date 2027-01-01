package com.fuzstar.backend.creator.schedule.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.creator.schedule.model.CreatorCommissionProfile;
import com.fuzstar.backend.creator.schedule.model.CreatorScheduleSlot;
import com.fuzstar.backend.creator.schedule.service.CreatorScheduleService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/creators/schedules")
@Tag(name = "Creator / Maker Schedule & Queue Board (Display-Only)")
public class CreatorScheduleController {

    private final CreatorScheduleService service;

    public CreatorScheduleController(CreatorScheduleService service) {
        this.service = service;
    }

    @PutMapping("/me")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Update my commission status light and showcase profile (no payments)")
    public ApiResponse<CreatorCommissionProfile> upsertMyProfile(@AuthenticationPrincipal AuthPrincipal principal,
                                                                 @Valid @RequestBody ProfileRequest req) {
        return ApiResponse.ok(service.upsertProfile(principal.userId(), req.roleType(), req.statusLight(),
                req.priceMinHint(), req.priceMaxHint(), req.currencyHint(), req.leadTimeWeeks(),
                req.termsUrl(), req.externalLinks(), req.note()));
    }

    @GetMapping("/{creatorId}")
    @Operation(summary = "Get a creator's schedule board and public queue slots")
    public ApiResponse<Map<String, Object>> getBoard(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @PathVariable Long creatorId) {
        boolean isOwner = principal != null && principal.userId().equals(creatorId);
        return ApiResponse.ok(service.getBoard(creatorId, isOwner));
    }

    @PostMapping("/me/slots")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Add a queue slot to my schedule board")
    public ApiResponse<CreatorScheduleSlot> addSlot(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @Valid @RequestBody SlotRequest req) {
        return ApiResponse.ok(service.addSlot(principal.userId(), req.slotLabel(), req.stage(),
                req.progressPercent(), req.estimatedMonth(), req.isPublic(), req.sortOrder()));
    }

    @PatchMapping("/me/slots/{slotId}")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Update a queue slot stage or progress")
    public ApiResponse<CreatorScheduleSlot> updateSlot(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long slotId,
                                                    @Valid @RequestBody UpdateSlotRequest req) {
        return ApiResponse.ok(service.updateSlot(principal.userId(), slotId, req.stage(), req.progressPercent(), req.isPublic()));
    }

    @DeleteMapping("/me/slots/{slotId}")
    @Operation(summary = "Delete a queue slot from my schedule board")
    public ApiResponse<Void> deleteSlot(@AuthenticationPrincipal AuthPrincipal principal,
                                        @PathVariable Long slotId) {
        service.deleteSlot(principal.userId(), slotId);
        return ApiResponse.ok();
    }

    @PostMapping("/{creatorId}/subscribe")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Subscribe to open-slot notifications for a creator")
    public ApiResponse<Void> subscribe(@AuthenticationPrincipal AuthPrincipal principal,
                                       @PathVariable Long creatorId) {
        service.subscribe(principal.userId(), creatorId);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{creatorId}/subscribe")
    @Operation(summary = "Unsubscribe from open-slot notifications for a creator")
    public ApiResponse<Void> unsubscribe(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long creatorId) {
        service.unsubscribe(principal.userId(), creatorId);
        return ApiResponse.ok();
    }

    public record ProfileRequest(
            @Size(max = 32) String roleType,
            @Size(max = 24) String statusLight,
            Integer priceMinHint,
            Integer priceMaxHint,
            @Size(max = 12) String currencyHint,
            Integer leadTimeWeeks,
            @Size(max = 500) String termsUrl,
            @Size(max = 10) List<@Size(max = 500) String> externalLinks,
            @Size(max = 500) String note
    ) {}

    public record SlotRequest(
            @NotBlank @Size(max = 120) String slotLabel,
            @Size(max = 24) String stage,
            Integer progressPercent,
            @Size(max = 16) String estimatedMonth,
            Boolean isPublic,
            Integer sortOrder
    ) {}

    public record UpdateSlotRequest(@Size(max = 24) String stage, Integer progressPercent, Boolean isPublic) {}
}
