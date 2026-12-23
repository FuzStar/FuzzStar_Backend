package com.fuzstar.backend.ops.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.ops.mapper.OpsWebhookMapper;
import com.fuzstar.backend.ops.model.OpsWebhook;
import com.fuzstar.backend.ops.service.OpsWebhookService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/webhooks")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Ops & Security Alert Webhooks")
public class OpsWebhookController {

    private final OpsWebhookMapper mapper;

    public OpsWebhookController(OpsWebhookMapper mapper) {
        this.mapper = mapper;
    }

    @GetMapping
    public ApiResponse<List<OpsWebhook>> list() {
        List<OpsWebhook> rows = mapper.selectList(new LambdaQueryWrapper<OpsWebhook>()
                .orderByDesc(OpsWebhook::getCreatedAt));
        rows.forEach(r -> r.setSecretKey(r.getSecretKey() == null || r.getSecretKey().isBlank() ? "" : "***"));
        return ApiResponse.ok(rows);
    }

    @PostMapping
    public ApiResponse<OpsWebhook> create(@Valid @RequestBody CreateWebhookRequest req,
                                          @AuthenticationPrincipal AuthPrincipal principal) {
        OpsWebhookService.validateSafeUrl(req.targetUrl());
        OffsetDateTime now = OffsetDateTime.now();
        OpsWebhook w = new OpsWebhook();
        w.setName(req.name().trim());
        w.setTargetUrl(req.targetUrl().trim());
        w.setSecretKey(req.secretKey() == null ? "" : req.secretKey().trim());
        w.setEventTypes(req.eventTypes() == null ? List.of("*") : req.eventTypes());
        w.setEnabled(req.enabled() == null || req.enabled());
        w.setCreatedBy(principal.userId());
        w.setCreatedAt(now);
        w.setUpdatedAt(now);
        mapper.insert(w);
        w.setSecretKey(w.getSecretKey().isBlank() ? "" : "***");
        return ApiResponse.ok(w);
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        mapper.deleteById(id);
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
