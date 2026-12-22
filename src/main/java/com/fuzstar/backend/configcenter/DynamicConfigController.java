package com.fuzstar.backend.configcenter;

import com.fuzstar.backend.audit.service.AuditService;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Dynamic Config")
public class DynamicConfigController {

    private final DynamicConfigService configService;
    private final AuditService auditService;

    public DynamicConfigController(DynamicConfigService configService, AuditService auditService) {
        this.configService = configService;
        this.auditService = auditService;
    }

    @GetMapping("/api/v1/configs/public")
    @Operation(summary = "Get public runtime configs for React SPA")
    public ApiResponse<Map<String, String>> publicConfigs() {
        return ApiResponse.ok(configService.getPublicConfigs());
    }

    @GetMapping("/api/v1/admin/configs")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List all dynamic configs")
    public ApiResponse<List<SystemConfig>> listAll(@RequestParam(required = false) String category) {
        return ApiResponse.ok(configService.listAll(category));
    }

    @PutMapping("/api/v1/admin/configs/{key}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Update a dynamic config value and evict Redis cache immediately")
    public ApiResponse<SystemConfig> update(
            @PathVariable String key,
            @Valid @RequestBody UpdateConfigRequest req,
            @AuthenticationPrincipal AuthPrincipal principal) {
        SystemConfig updated = configService.updateConfig(key, req.value(), principal.userId());
        auditService.record(principal.userId(), "CONFIG_UPDATED", "CONFIG", key, Map.of());
        return ApiResponse.ok(updated);
    }

    public record UpdateConfigRequest(@NotNull String value) {}
}
