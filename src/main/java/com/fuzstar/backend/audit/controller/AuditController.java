package com.fuzstar.backend.audit.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.moderation.mapper.AuditLogMapper;
import com.fuzstar.backend.moderation.model.AuditLog;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/audit")
public class AuditController {
    private final AuditLogService auditLogService;
    private final AuditLogMapper auditLogMapper;

    public AuditController(AuditLogService auditLogService, AuditLogMapper auditLogMapper) {
        this.auditLogService = auditLogService;
        this.auditLogMapper = auditLogMapper;
    }

    @GetMapping("/verify")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Map<String, Object>> verify() {
        return ApiResponse.ok(auditLogService.verifyChain());
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<List<AuditLog>> recent(@RequestParam(defaultValue = "50") int limit) {
        int bounded = Math.max(1, Math.min(200, limit));
        return ApiResponse.ok(auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .orderByDesc(AuditLog::getId)
                .last("LIMIT " + bounded)));
    }

    @GetMapping(value = "/export", produces = "text/plain;charset=UTF-8")
    @PreAuthorize("hasRole('ADMIN')")
    public String exportJsonl(@RequestParam(defaultValue = "200") int limit) {
        int bounded = Math.max(1, Math.min(1000, limit));
        JsonMapper jm = JsonMapper.builder().build();
        StringBuilder sb = new StringBuilder();
        sb.append(jm.writeValueAsString(Map.of("header", "fuzzstar-audit-export-v1", "chainVerification", auditLogService.verifyChain()))).append('\n');
        List<AuditLog> rows = auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .orderByAsc(AuditLog::getId)
                .last("LIMIT " + bounded));
        for (AuditLog row : rows) {
            sb.append(jm.writeValueAsString(row)).append('\n');
        }
        return sb.toString();
    }
}
