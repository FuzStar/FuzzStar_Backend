package com.fuzstar.backend.ops.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.ops.model.OpsWebhook;
import com.fuzstar.backend.ops.service.OpsWebhookAdminService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/webhooks")
@PreAuthorize("@rbac.hasPerm('webhook:manage')")
@Tag(name = "Ops & Security Alert Webhooks")
public class OpsWebhookController {

    private final OpsWebhookAdminService service;

    public OpsWebhookController(OpsWebhookAdminService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<OpsWebhook>> list() {
        return ApiResponse.ok(service.list());
    }

    @PostMapping
    public ApiResponse<OpsWebhook> create(@Valid @RequestBody CreateWebhookRequest req,
                                          @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.create(req.name(), req.targetUrl(), req.secretKey(),
                req.eventTypes(), req.enabled(), principal.userId()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok();
    }

    public record CreateWebhookRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 2048) String targetUrl,
            @Size(max = 256) String secretKey,
            @Size(max = 50) List<@Size(max = 64) String> eventTypes,
            Boolean enabled
    ) {}
}
