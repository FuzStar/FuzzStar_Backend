package com.fuzstar.backend.compliance.approval.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.compliance.approval.mapper.AdminApprovalRequestMapper;
import com.fuzstar.backend.compliance.approval.model.AdminApprovalRequest;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Four-Eyes (dual-admin) approval workflow for high-risk administrative actions.
 * Strictly forbids self-approval.
 */
@Service
public class FourEyesApprovalService {

    private final AdminApprovalRequestMapper mapper;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    public FourEyesApprovalService(AdminApprovalRequestMapper mapper,
                                   DynamicConfigService configService,
                                   AuditLogService auditLogService) {
        this.mapper = mapper;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public AdminApprovalRequest submit(Long requesterId,
                                       String actionType,
                                       String targetType,
                                       String targetId,
                                       String payloadJson,
                                       String reason) {
        int expiryHours = Math.max(1, configService.getInt("security.four_eyes.expiry_hours"));
        OffsetDateTime now = OffsetDateTime.now();

        AdminApprovalRequest req = new AdminApprovalRequest();
        if (actionType == null || actionType.isBlank() || targetType == null || targetType.isBlank()
                || targetId == null || targetId.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "actionType, targetType and targetId are required");
        }
        req.setActionType(actionType.trim().toUpperCase());
        req.setTargetType(targetType.trim().toUpperCase());
        req.setTargetId(targetId.trim());
        req.setPayloadJson(payloadJson == null || payloadJson.isBlank() ? "{}" : payloadJson);
        req.setReason(reason == null ? "" : reason.trim());
        req.setStatus("PENDING");
        req.setRequestedBy(requesterId);
        req.setReviewNote("");
        req.setCreatedAt(now);
        req.setExpiresAt(now.plusHours(expiryHours));
        mapper.insert(req);

        if (auditLogService != null) {
            auditLogService.record(requesterId, "FOUR_EYES_SUBMITTED", req.getTargetType(), req.getTargetId(),
                    Map.of("requestId", String.valueOf(req.getId()), "actionType", req.getActionType()));
        }
        return req;
    }

    public List<AdminApprovalRequest> listPending() {
        return mapper.selectList(new LambdaQueryWrapper<AdminApprovalRequest>()
                .eq(AdminApprovalRequest::getStatus, "PENDING")
                .orderByDesc(AdminApprovalRequest::getCreatedAt));
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public AdminApprovalRequest approve(Long id, Long reviewerId, String note) {
        AdminApprovalRequest req = loadPendingOrThrow(id);
        if (reviewerId.equals(req.getRequestedBy())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Four-eyes policy forbids self-approval");
        }
        req.setStatus("APPROVED");
        req.setReviewedBy(reviewerId);
        req.setReviewNote(note == null ? "" : note.trim());
        req.setReviewedAt(OffsetDateTime.now());
        mapper.updateById(req);

        if (auditLogService != null) {
            auditLogService.record(reviewerId, "FOUR_EYES_APPROVED", req.getTargetType(), req.getTargetId(),
                    Map.of("requestId", String.valueOf(req.getId()), "requestedBy", String.valueOf(req.getRequestedBy())));
        }
        return req;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public AdminApprovalRequest reject(Long id, Long reviewerId, String note) {
        AdminApprovalRequest req = loadPendingOrThrow(id);
        if (reviewerId.equals(req.getRequestedBy())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Four-eyes policy forbids self-review");
        }
        req.setStatus("REJECTED");
        req.setReviewedBy(reviewerId);
        req.setReviewNote(note == null ? "" : note.trim());
        req.setReviewedAt(OffsetDateTime.now());
        mapper.updateById(req);

        if (auditLogService != null) {
            auditLogService.record(reviewerId, "FOUR_EYES_REJECTED", req.getTargetType(), req.getTargetId(),
                    Map.of("requestId", String.valueOf(req.getId()), "requestedBy", String.valueOf(req.getRequestedBy())));
        }
        return req;
    }

    private AdminApprovalRequest loadPendingOrThrow(Long id) {
        AdminApprovalRequest req = mapper.selectById(id);
        if (req == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Approval request not found");
        }
        if (!"PENDING".equals(req.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Approval request is already " + req.getStatus());
        }
        if (req.getExpiresAt() != null && req.getExpiresAt().isBefore(OffsetDateTime.now())) {
            req.setStatus("EXPIRED");
            mapper.updateById(req);
            throw new BusinessException(ErrorCode.CONFLICT, "Approval request has expired");
        }
        return req;
    }
}
