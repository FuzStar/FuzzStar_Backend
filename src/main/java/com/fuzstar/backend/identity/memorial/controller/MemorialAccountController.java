package com.fuzstar.backend.identity.memorial.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.identity.memorial.service.MemorialAccountService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Memorial Accounts")
public class MemorialAccountController {

    private final MemorialAccountService memorialAccountService;

    public MemorialAccountController(MemorialAccountService memorialAccountService) {
        this.memorialAccountService = memorialAccountService;
    }

    @GetMapping("/memorials/{username}")
    @Operation(summary = "View public memorial profile information for a memorialized account")
    public ApiResponse<MemorialAccountService.PublicMemorialView> getPublicMemorial(@PathVariable String username) {
        return ApiResponse.ok(memorialAccountService.getPublicMemorialByUsername(username));
    }

    @PostMapping("/memorials/requests")
    @RequireFeature(configKey = "feature.memorial_account.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Submit a memorialization or reversal request (requires four-eyes admin approval)")
    public ApiResponse<MemorialAccountService.MemorialRequestView> submitRequest(
            @Valid @RequestBody SubmitMemorialRequest req,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(memorialAccountService.submitRequest(
                principal.userId(),
                new MemorialAccountService.SubmitRequestCmd(
                        req.targetUserId(),
                        req.requesterEmail(),
                        req.relationship(),
                        req.requestType(),
                        req.reason(),
                        req.evidenceMediaId(),
                        req.memorialDate(),
                        req.epitaph()
                )
        ));
    }

    @GetMapping("/admin/memorials/requests")
    @PreAuthorize("@rbac.hasPerm('memorial:approve')")
    @Operation(summary = "Admin: list memorial account requests")
    public ApiResponse<List<MemorialAccountService.MemorialRequestView>> listRequests(
            @RequestParam(required = false) String status) {
        return ApiResponse.ok(memorialAccountService.listRequests(status));
    }

    @PostMapping("/admin/memorials/requests/{id}/approve")
    @PreAuthorize("@rbac.hasPerm('memorial:approve')")
    @Operation(summary = "Admin: approve a memorial account request (strictly forbids self-approval)")
    public ApiResponse<MemorialAccountService.MemorialRequestView> approveRequest(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ReviewRequest req,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(memorialAccountService.approveRequest(
                id, principal.userId(), req == null ? null : req.note()));
    }

    @PostMapping("/admin/memorials/requests/{id}/reject")
    @PreAuthorize("@rbac.hasPerm('memorial:approve')")
    @Operation(summary = "Admin: reject a memorial account request")
    public ApiResponse<MemorialAccountService.MemorialRequestView> rejectRequest(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ReviewRequest req,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(memorialAccountService.rejectRequest(
                id, principal.userId(), req == null ? null : req.note()));
    }

    public record SubmitMemorialRequest(
            @NotNull Long targetUserId,
            @Email @Size(max = 255) String requesterEmail,
            @Size(max = 64) String relationship,
            @Size(max = 32) String requestType,
            @Size(max = 1000) String reason,
            Long evidenceMediaId,
            LocalDate memorialDate,
            @Size(max = 500) String epitaph
    ) {}

    public record ReviewRequest(@Size(max = 500) String note) {}
}
