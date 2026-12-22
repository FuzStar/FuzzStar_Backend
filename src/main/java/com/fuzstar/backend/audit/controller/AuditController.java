package com.fuzstar.backend.audit.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.audit.mapper.HashChainHashChainAuditLogMapper;
import com.fuzstar.backend.audit.model.AuditLog;
import com.fuzstar.backend.audit.service.AuditService;
import com.fuzstar.backend.common.api.ApiResponse;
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
    private final AuditService auditService;
    private final HashChainAuditLogMapper auditLogMapper;

    public AuditController(AuditService auditService, HashChainAuditLogMapper auditLogMapper) {
        this.auditService = auditService;
        this.auditLogMapper = auditLogMapper;
    }

    @GetMapping("/verify")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Map<String, Object>> verify() {
        return ApiResponse.ok(auditService.verifyChain());
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<List<AuditLog>> recent(@RequestParam(defaultValue = "50") int limit) {
        int bounded = Math.max(1, Math.min(200, limit));
        return ApiResponse.ok(auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .orderByDesc(AuditLog::getId)
                .last("LIMIT " + bounded)));
    }
}
