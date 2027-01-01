package com.fuzstar.backend.identity.memorial.phase2.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.identity.memorial.phase2.model.MemorialFeaturedItem;
import com.fuzstar.backend.identity.memorial.phase2.model.MemorialTribute;
import com.fuzstar.backend.identity.memorial.phase2.model.UserLegacyContact;
import com.fuzstar.backend.identity.memorial.phase2.service.MemorialPhase2Service;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Memorial Accounts Phase 2 (Legacy Contacts, Tributes, Featured)")
public class MemorialPhase2Controller {

    private final MemorialPhase2Service service;

    public MemorialPhase2Controller(MemorialPhase2Service service) {
        this.service = service;
    }

    @PostMapping("/memorials/legacy-contacts")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Designate a legacy contact for my account")
    public ApiResponse<UserLegacyContact> designate(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @Valid @RequestBody DesignateRequest req) {
        return ApiResponse.ok(service.designateLegacyContact(principal.userId(), req.contactUserId(), req.note()));
    }

    @PostMapping("/memorials/legacy-contacts/{id}/respond")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Accept or decline a legacy contact invitation")
    public ApiResponse<UserLegacyContact> respond(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long id,
                                                  @Valid @RequestBody RespondRequest req) {
        return ApiResponse.ok(service.respondLegacyContact(principal.userId(), id, Boolean.TRUE.equals(req.accept())));
    }

    @GetMapping("/memorials/legacy-contacts/me")
    @Operation(summary = "List my designated legacy contacts")
    public ApiResponse<List<UserLegacyContact>> myContacts(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.listMyLegacyContacts(principal.userId()));
    }

    @PostMapping("/memorials/{memorialUserId}/tributes")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Submit a flower or message tribute to a memorialized profile")
    public ApiResponse<MemorialTribute> submitTribute(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long memorialUserId,
                                                      @Valid @RequestBody TributeRequest req) {
        return ApiResponse.ok(service.submitTribute(principal.userId(), memorialUserId, req.tributeType(), req.content()));
    }

    @GetMapping("/memorials/{memorialUserId}/tributes")
    @Operation(summary = "List visible tributes on a memorialized profile")
    public ApiResponse<List<MemorialTribute>> listTributes(@PathVariable Long memorialUserId) {
        return ApiResponse.ok(service.listVisibleTributes(memorialUserId));
    }

    @GetMapping("/memorials/{memorialUserId}/featured")
    @Operation(summary = "List featured read-only items on a memorialized profile")
    public ApiResponse<List<MemorialFeaturedItem>> listFeatured(@PathVariable Long memorialUserId) {
        return ApiResponse.ok(service.listFeaturedItems(memorialUserId));
    }

    @PostMapping("/admin/memorials/tributes/{tributeId}/review")
    @PreAuthorize("@rbac.hasPerm('memorial:approve')")
    @Operation(summary = "Admin: approve or reject a memorial tribute")
    public ApiResponse<MemorialTribute> reviewTribute(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long tributeId,
                                                      @Valid @RequestBody ReviewRequest req) {
        return ApiResponse.ok(service.reviewTribute(principal.userId(), tributeId, Boolean.TRUE.equals(req.approve())));
    }

    @PostMapping("/admin/memorials/{memorialUserId}/featured")
    @PreAuthorize("@rbac.hasPerm('memorial:approve')")
    @Operation(summary = "Admin: add a featured read-only item to a memorialized profile")
    public ApiResponse<MemorialFeaturedItem> addFeatured(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @PathVariable Long memorialUserId,
                                                         @Valid @RequestBody FeaturedRequest req) {
        return ApiResponse.ok(service.addFeaturedItem(principal.userId(), memorialUserId,
                req.itemType(), req.itemId(), req.sortOrder() == null ? 0 : req.sortOrder()));
    }

    public record DesignateRequest(@NotNull Long contactUserId, @Size(max = 500) String note) {}
    public record RespondRequest(@NotNull Boolean accept) {}
    public record TributeRequest(@Size(max = 24) String tributeType, @Size(max = 500) String content) {}
    public record ReviewRequest(@NotNull Boolean approve) {}
    public record FeaturedRequest(@NotNull @Size(max = 24) String itemType, @NotNull Long itemId, Integer sortOrder) {}
}
