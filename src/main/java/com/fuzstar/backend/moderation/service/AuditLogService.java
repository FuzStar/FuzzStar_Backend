package com.fuzstar.backend.moderation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.moderation.mapper.AuditLogMapper;
import com.fuzstar.backend.audit.service.AuditService;
import com.fuzstar.backend.moderation.model.AuditLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Service
public class AuditLogService {
    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);

    private final AuditLogMapper auditLogMapper;
    private final JsonMapper jsonMapper;
    @Autowired(required = false)
    private AuditService chainedAuditService;

    public AuditLogService(AuditLogMapper auditLogMapper, JsonMapper jsonMapper) {
        this.auditLogMapper = auditLogMapper;
        this.jsonMapper = jsonMapper;
    }

    public void record(Long actorId, String action, String targetType, Object targetId, Map<String, Object> details, String ipHash) {
        if (chainedAuditService != null) {
            chainedAuditService.record(actorId, action, targetType,
                    targetId == null ? "" : String.valueOf(targetId), details);
            return;
        }
        try {
            AuditLog entry = new AuditLog();
            entry.setActorId(actorId);
            entry.setAction(action);
            entry.setTargetType(targetType == null ? "" : targetType);
            entry.setTargetId(targetId == null ? "" : String.valueOf(targetId));
            entry.setDetails(details == null || details.isEmpty() ? "{}" : jsonMapper.writeValueAsString(details));
            entry.setIpHash(ipHash);
            entry.setCreatedAt(OffsetDateTime.now());
            auditLogMapper.insert(entry);
        } catch (Exception e) {
            log.warn("Failed to persist audit log action={}: {}", action, e.getMessage());
        }
    }

    public List<AuditLog> listRecent(String action, int limit) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        return auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .eq(action != null && !action.isBlank(), AuditLog::getAction, action)
                .orderByDesc(AuditLog::getCreatedAt)
                .last("LIMIT " + safeLimit));
    }
}
