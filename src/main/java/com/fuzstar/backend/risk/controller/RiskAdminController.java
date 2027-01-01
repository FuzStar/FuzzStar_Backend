package com.fuzstar.backend.risk.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.risk.model.RiskEntityList;
import com.fuzstar.backend.risk.model.RiskEvent;
import com.fuzstar.backend.risk.model.RiskRule;
import com.fuzstar.backend.risk.service.RiskEngineService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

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
    public ApiResponse<RiskRule> saveRule(@Valid @RequestBody RiskRule rule) {
        return ApiResponse.ok(service.saveRule(rule));
    }

    @GetMapping("/events")
    @Operation(summary = "List recent triggered risk events")
    public ApiResponse<List<RiskEvent>> recentEvents(@RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(service.recentEvents(limit));
    }

    @PostMapping("/entities")
    @Operation(summary = "Add an entry to risk white/black/gray entity list")
    public ApiResponse<RiskEntityList> addEntity(@Valid @RequestBody RiskEntityList entity) {
        return ApiResponse.ok(service.addEntity(entity));
    }
}
