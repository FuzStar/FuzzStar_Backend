package com.fuzstar.backend.admin.controller;

import com.fuzstar.backend.admin.service.AdminBulkCleanupService;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/ops")
@PreAuthorize("@rbac.hasPerm('moderation:review') and hasRole('ADMIN')")
@Tag(name = "Admin - Bulk Cleanup Console (Anti-Spam Purge)")
public class AdminBulkCleanupController {

    private final AdminBulkCleanupService service;

    public AdminBulkCleanupController(AdminBulkCleanupService service) {
        this.service = service;
    }

    @PostMapping("/users/{userId}/purge-recent")
    @Operation(summary = "Preview (dryRun=true) or soft-purge recent artworks, comments, forum posts, and chat messages by user")
    public ApiResponse<Map<String, Object>> purgeRecent(@AuthenticationPrincipal AuthPrincipal principal,
                                                        @PathVariable Long userId,
                                                        @Valid @RequestBody PurgeRequest req) {
        int hours = req.hours() == null ? 24 : req.hours();
        boolean dryRun = req.dryRun() == null || req.dryRun();
        return ApiResponse.ok(service.purgeRecentByUser(principal.userId(), userId, hours, dryRun, req.reason()));
    }

    public record PurgeRequest(Integer hours, Boolean dryRun, @Size(max = 500) String reason) {}
}
