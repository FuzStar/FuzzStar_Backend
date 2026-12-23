package com.fuzstar.backend.compliance.copyright.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.compliance.copyright.mapper.CopyrightTakedownMapper;
import com.fuzstar.backend.compliance.copyright.model.CopyrightTakedown;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class CopyrightTakedownService {

    private final CopyrightTakedownMapper mapper;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    public CopyrightTakedownService(CopyrightTakedownMapper mapper,
                                    DynamicConfigService configService,
                                    AuditLogService auditLogService) {
        this.mapper = mapper;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public CopyrightTakedown submitClaim(Long claimantUserId,
                                       String claimantName,
                                       String claimantContact,
                                       String targetType,
                                       Long targetId,
                                       String originalWorkUrl,
                                       List<Long> proofMediaIds,
                                       String statement) {
        if (!configService.getBoolean("compliance.copyright.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Copyright takedown workflow is disabled");
        }
        CopyrightTakedown row = new CopyrightTakedown();
        row.setClaimantUserId(claimantUserId);
        row.setClaimantName(claimantName.trim());
        row.setClaimantContact(claimantContact.trim());
        row.setTargetType(targetType.trim().toUpperCase(Locale.ROOT));
        row.setTargetId(targetId);
        row.setOriginalWorkUrl(originalWorkUrl == null ? "" : originalWorkUrl.trim());
        row.setProofMediaIds(proofMediaIds == null ? List.of() : proofMediaIds);
        row.setStatement(statement.trim());
        row.setStatus("PENDING");
        row.setReviewNote("");
        row.setCounterNoticeStatement("");
        row.setCreatedAt(OffsetDateTime.now());
        mapper.insert(row);

        if (auditLogService != null) {
            auditLogService.record(claimantUserId, "COPYRIGHT_CLAIM_SUBMITTED", row.getTargetType(), String.valueOf(targetId),
                    Map.of("claimId", String.valueOf(row.getId())));
        }
        return row;
    }

    public List<CopyrightTakedown> listClaims(String status) {
        LambdaQueryWrapper<CopyrightTakedown> q = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            q.eq(CopyrightTakedown::getStatus, status.trim().toUpperCase(Locale.ROOT));
        }
        return mapper.selectList(q.orderByDesc(CopyrightTakedown::getCreatedAt));
    }

    @Transactional
    public CopyrightTakedown reviewClaim(Long claimId, Long reviewerId, boolean approve, String note) {
        CopyrightTakedown row = mapper.selectById(claimId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Copyright claim not found");
        }
        if (!"PENDING".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Claim is already " + row.getStatus());
        }
        row.setStatus(approve ? "TAKEDOWN_APPLIED" : "REJECTED");
        row.setReviewerId(reviewerId);
        row.setReviewNote(note == null ? "" : note.trim());
        row.setReviewedAt(OffsetDateTime.now());
        mapper.updateById(row);

        if (auditLogService != null) {
            auditLogService.record(reviewerId, approve ? "COPYRIGHT_TAKEDOWN_APPLIED" : "COPYRIGHT_CLAIM_REJECTED",
                    row.getTargetType(), String.valueOf(row.getTargetId()),
                    Map.of("claimId", String.valueOf(claimId)));
        }
        return row;
    }

    @Transactional
    public CopyrightTakedown submitCounterNotice(Long claimId, Long userId, String statement) {
        CopyrightTakedown row = mapper.selectById(claimId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Copyright claim not found");
        }
        if (!"TAKEDOWN_APPLIED".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Counter-notice is only allowed after takedown is applied");
        }
        row.setStatus("COUNTER_NOTICE_FILED");
        row.setCounterNoticeUserId(userId);
        row.setCounterNoticeStatement(statement.trim());
        row.setCounterNoticeAt(OffsetDateTime.now());
        mapper.updateById(row);

        if (auditLogService != null) {
            auditLogService.record(userId, "COPYRIGHT_COUNTER_NOTICE_FILED",
                    row.getTargetType(), String.valueOf(row.getTargetId()),
                    Map.of("claimId", String.valueOf(claimId)));
        }
        return row;
    }

    @Transactional
    public CopyrightTakedown restoreContent(Long claimId, Long reviewerId, String note) {
        CopyrightTakedown row = mapper.selectById(claimId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Copyright claim not found");
        }
        if (!"COUNTER_NOTICE_FILED".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Content can only be restored after a counter-notice");
        }
        row.setStatus("RESTORED");
        row.setReviewerId(reviewerId);
        row.setReviewNote(note == null ? "" : note.trim());
        row.setReviewedAt(OffsetDateTime.now());
        mapper.updateById(row);

        if (auditLogService != null) {
            auditLogService.record(reviewerId, "COPYRIGHT_CONTENT_RESTORED",
                    row.getTargetType(), String.valueOf(row.getTargetId()),
                    Map.of("claimId", String.valueOf(claimId)));
        }
        return row;
    }
}
