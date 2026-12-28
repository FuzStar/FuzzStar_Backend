package com.fuzstar.backend.audit.controller;

import com.fuzstar.backend.audit.service.AuditAdminService;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.moderation.model.AuditLog;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/audit")
public class AuditController {

    private final AuditAdminService service;

    public AuditController(AuditAdminService service) {
        this.service = service;
    }

    @GetMapping("/verify")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Map<String, Object>> verify() {
        return ApiResponse.ok(service.verify());
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<List<AuditLog>> recent(@RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(service.recent(limit));
    }

    @GetMapping(value = "/export", produces = "text/plain;charset=UTF-8")
    @PreAuthorize("hasRole('ADMIN')")
    public String exportJsonl(@RequestParam(defaultValue = "200") int limit) {
        return service.exportJsonl(limit);
    }
}
