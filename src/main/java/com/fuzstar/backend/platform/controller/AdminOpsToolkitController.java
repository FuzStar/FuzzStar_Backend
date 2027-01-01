package com.fuzstar.backend.platform.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.platform.service.AdminOpsToolkitService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/ops")
@PreAuthorize("@rbac.hasPerm('ops:manage')")
@Tag(name = "Admin - 360 Diagnostics & Sensitive Word Dry-Run")
public class AdminOpsToolkitController {

    private final AdminOpsToolkitService service;

    public AdminOpsToolkitController(AdminOpsToolkitService service) {
        this.service = service;
    }

    @GetMapping("/users/{userId}/360")
    @Operation(summary = "Masked 360 diagnostic view for user support & appeal reviews")
    public ApiResponse<Map<String, Object>> user360(@PathVariable Long userId) {
        return ApiResponse.ok(service.user360(userId));
    }

    @PostMapping("/sensitive-words/dry-run")
    @Operation(summary = "Test sample text against active sensitive words before publishing changes")
    public ApiResponse<Map<String, Object>> dryRun(@Valid @RequestBody DryRunRequest req) {
        return ApiResponse.ok(service.dryRun(req == null ? null : req.text()));
    }

    @PostMapping("/sensitive-words/batch-import")
    public ApiResponse<Map<String, Object>> batchImport(@Valid @RequestBody BatchImportRequest req) {
        return ApiResponse.ok(service.batchImport(req == null ? null : req.words(), req == null ? null : req.action()));
    }

    public record DryRunRequest(@Size(max = 10000) String text) {}
    public record BatchImportRequest(@Size(max = 500) List<@Size(max = 100) String> words, @Size(max = 16) String action) {}
}
