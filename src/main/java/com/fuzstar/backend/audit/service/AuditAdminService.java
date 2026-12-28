package com.fuzstar.backend.audit.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.moderation.mapper.AuditLogMapper;
import com.fuzstar.backend.moderation.model.AuditLog;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

@Service
public class AuditAdminService {

    private final AuditLogService auditLogService;
    private final AuditLogMapper auditLogMapper;

    public AuditAdminService(AuditLogService auditLogService, AuditLogMapper auditLogMapper) {
        this.auditLogService = auditLogService;
        this.auditLogMapper = auditLogMapper;
    }

    public Map<String, Object> verify() {
        return auditLogService.verifyChain();
    }

    public List<AuditLog> recent(int limit) {
        int bounded = Math.max(1, Math.min(200, limit));
        return auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .orderByDesc(AuditLog::getId)
                .last("LIMIT " + bounded));
    }

    public String exportJsonl(int limit) {
        int bounded = Math.max(1, Math.min(1000, limit));
        JsonMapper jm = JsonMapper.builder().build();
        StringBuilder sb = new StringBuilder();
        sb.append(jm.writeValueAsString(Map.of("header", "fuzzstar-audit-export-v1",
                "chainVerification", auditLogService.verifyChain()))).append('\n');
        List<AuditLog> rows = auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .orderByAsc(AuditLog::getId)
                .last("LIMIT " + bounded));
        for (AuditLog row : rows) {
            sb.append(jm.writeValueAsString(row)).append('\n');
        }
        return sb.toString();
    }
}
