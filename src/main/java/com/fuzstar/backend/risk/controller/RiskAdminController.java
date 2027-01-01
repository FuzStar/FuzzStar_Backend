package com.fuzstar.backend.risk.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.risk.model.RiskEntityList;
import com.fuzstar.backend.risk.model.RiskEvent;
import com.fuzstar.backend.risk.model.RiskRule;
import com.fuzstar.backend.risk.service.RiskEngineService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/risk")
@PreAuthorize("@rbac.hasPerm('risk:manage')")
@Tag(name = "Admin - Risk Engine Rules, Entity Lists & Events")
public class RiskAdminController {

    private final RiskEngineService service;

    public RiskAdminController(RiskEngineService service) {
        this.service = service;
    }

    @GetMapping("/rules")
    @Operation(summary = "List all risk engine rules")
    public ApiResponse<List<RiskRule>> listRules() {
        return ApiResponse.ok(service.listRules());
    }

    @PostMapping("/rules")
    @Operation(summary = "Create or update a risk rule")
    public ApiResponse<RiskRule> saveRule(@Valid @RequestBody SaveRiskRuleRequest req) {
        return ApiResponse.ok(service.saveRule(req.id(), req.ruleCode(), req.scene(),
                req.conditionExprJson(), req.scoreDelta(), req.actionHint(),
                req.priority(), req.enabled(), req.description()));
    }

    @GetMapping("/events")
    @Operation(summary = "List recent triggered risk events")
    public ApiResponse<List<RiskEvent>> recentEvents(@RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(service.recentEvents(limit));
    }

    @PostMapping("/entities")
    @Operation(summary = "Add an entry to risk white/black/gray entity list")
    public ApiResponse<RiskEntityList> addEntity(@Valid @RequestBody AddRiskEntityRequest req) {
        return ApiResponse.ok(service.addEntity(req.listType(), req.entityType(),
                req.entityValue(), req.reason(), req.expiresAt()));
    }

    public record SaveRiskRuleRequest(
            Long id,
            @NotBlank @Size(max = 80) String ruleCode,
            @Size(max = 48) String scene,
            @Size(max = 2000) String conditionExprJson,
            Integer scoreDelta,
            @Size(max = 24) String actionHint,
            Integer priority,
            Boolean enabled,
            @Size(max = 500) String description
    ) {}

    public record AddRiskEntityRequest(
            @NotBlank @Size(max = 16) String listType,
            @NotBlank @Size(max = 24) String entityType,
            @NotBlank @Size(max = 255) String entityValue,
            @Size(max = 500) String reason,
            OffsetDateTime expiresAt
    ) {}
}
