package com.fuzstar.backend.fursona.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.time.AppTimeService;
import com.fuzstar.backend.fursona.mapper.FursuitLogMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.fursona.model.FursuitLog;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class FursuitLogService {

    private final FursuitMapper fursuitMapper;
    private final FursuitLogMapper logMapper;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;
    private final AppTimeService appTimeService;

    public FursuitLogService(FursuitMapper fursuitMapper,
                             FursuitLogMapper logMapper,
                             AbacPolicyEngine abac,
                             SensitiveWordSafetyAdapter safety,
                             AppTimeService appTimeService) {
        this.fursuitMapper = fursuitMapper;
        this.logMapper = logMapper;
        this.abac = abac;
        this.safety = safety;
        this.appTimeService = appTimeService;
    }

    public FursuitLog addLog(Long fursuitId, Long ownerId, String rawType, String title,
                             String content, Long conventionId, LocalDate eventDate) {
        Fursuit s = fursuitMapper.selectById(fursuitId);
        if (s == null || s.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        if (!s.getOwnerUserId().equals(ownerId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only fursuit owner can add logs");
        }
        String type = "OUTING_PUBLIC".equalsIgnoreCase(rawType) ? "OUTING_PUBLIC" : "CARE_PRIVATE";
        String safeTitle = safety.sanitizePlainText(title);
        String safeContent = safety.sanitizeMarkdownText(content);
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(safeTitle + " " + safeContent);
        if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
        FursuitLog entry = new FursuitLog();
        entry.setFursuitId(fursuitId);
        entry.setOwnerUserId(ownerId);
        entry.setLogType(type);
        entry.setTitle(safeTitle);
        entry.setContent(safeContent);
        entry.setConventionId(conventionId);
        entry.setEventDate(eventDate == null ? appTimeService.businessToday() : eventDate);
        entry.setCreatedAt(OffsetDateTime.now());
        logMapper.insert(entry);
        return entry;
    }

    public List<FursuitLog> listLogs(Long fursuitId, Long viewerId, String role) {
        Fursuit s = fursuitMapper.selectById(fursuitId);
        if (s == null || s.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        abac.assertCanView(viewerId, role, s.getOwnerUserId(), s.getVisibility(), "APPROVED");
        boolean isOwner = viewerId != null && viewerId.equals(s.getOwnerUserId());
        return logMapper.selectList(new LambdaQueryWrapper<FursuitLog>()
                .eq(FursuitLog::getFursuitId, fursuitId)
                .eq(!isOwner, FursuitLog::getLogType, "OUTING_PUBLIC")
                .orderByDesc(FursuitLog::getEventDate, FursuitLog::getCreatedAt));
    }
}
