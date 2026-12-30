package com.fuzstar.backend.identity.memorial.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.compliance.approval.model.AdminApprovalRequest;
import com.fuzstar.backend.compliance.approval.service.FourEyesApprovalService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.memorial.mapper.MemorialRequestMapper;
import com.fuzstar.backend.identity.memorial.mapper.UserMemorialProfileMapper;
import com.fuzstar.backend.identity.memorial.model.MemorialRequest;
import com.fuzstar.backend.identity.memorial.model.UserMemorialProfile;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.common.cache.AuthStateCache;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class MemorialAccountService {

    public static final String STATUS_MEMORIALIZED = "MEMORIALIZED";
    private static final Set<String> ALLOWED_REQUEST_TYPES = Set.of("MEMORIALIZE", "REVERSE");
    private static final Set<String> ALLOWED_RELATIONSHIPS = Set.of("FAMILY", "LEGACY_CONTACT", "EXECUTOR", "SELF_CORRECTION");

    private final UserMapper userMapper;
    private final UserMemorialProfileMapper profileMapper;
    private final MemorialRequestMapper requestMapper;
    private final FourEyesApprovalService fourEyesApprovalService;
    private final DynamicConfigService configService;
    private final RefreshTokenService refreshTokenService;
    private final AuditLogService auditLogService;
    @Autowired(required = false)
    private AuthStateCache authStateCache;

    public MemorialAccountService(UserMapper userMapper,
                                  UserMemorialProfileMapper profileMapper,
                                  MemorialRequestMapper requestMapper,
                                  FourEyesApprovalService fourEyesApprovalService,
                                  DynamicConfigService configService,
                                  RefreshTokenService refreshTokenService,
                                  AuditLogService auditLogService) {
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.requestMapper = requestMapper;
        this.fourEyesApprovalService = fourEyesApprovalService;
        this.configService = configService;
        this.refreshTokenService = refreshTokenService;
        this.auditLogService = auditLogService;
    }

    public void setAuthStateCache(AuthStateCache authStateCache) {
        this.authStateCache = authStateCache;
    }

    public PublicMemorialView getPublicMemorialByUsername(String username) {
        if (username == null || username.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Username is required");
        }
        User user = userMapper.findByUsernameActive(username.trim());
        if (user == null || !STATUS_MEMORIALIZED.equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Memorial profile not found");
        }
        UserMemorialProfile profile = profileMapper.selectById(user.getId());
        if (profile == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Memorial profile not found");
        }
        boolean allowTribute = configService.getBoolean("memorial.allow_tribute_notes");
        boolean noindex = Boolean.TRUE.equals(profile.getNoindex()) || configService.getBoolean("memorial.noindex_enabled");
        return new PublicMemorialView(
                user.getId(),
                user.getUsername(),
                user.getNickname(),
                user.getAvatarMediaId(),
                user.getBannerMediaId(),
                profile.getMemorializedAt(),
                profile.getMemorialDate(),
                profile.getEpitaph(),
                noindex,
                allowTribute
        );
    }

    @Transactional
    public MemorialRequestView submitRequest(Long requesterId, SubmitRequestCmd cmd) {
        assertEnabled();
        if (cmd == null || cmd.targetUserId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetUserId is required");
        }
        String type = normalizeType(cmd.requestType());
        String relationship = normalizeRelationship(cmd.relationship());
        User target = userMapper.selectById(cmd.targetUserId());
        if (target == null || "DELETED".equals(target.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Target user not found");
        }
        if ("MEMORIALIZE".equals(type) && STATUS_MEMORIALIZED.equals(target.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Account is already memorialized");
        }
        if ("REVERSE".equals(type) && !STATUS_MEMORIALIZED.equals(target.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Account is not currently memorialized");
        }
        Long existingPending = requestMapper.selectCount(new LambdaQueryWrapper<MemorialRequest>()
                .eq(MemorialRequest::getTargetUserId, target.getId())
                .eq(MemorialRequest::getRequestType, type)
                .eq(MemorialRequest::getStatus, "PENDING_APPROVAL"));
        if (existingPending != null && existingPending > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "A pending memorial request already exists for this user");
        }

        int retentionDays = Math.max(1, configService.getInt("memorial.evidence_retention_days"));
        OffsetDateTime now = OffsetDateTime.now();
        String reason = cmd.reason() == null ? "" : cmd.reason().trim();
        String epitaph = cmd.epitaph() == null ? "" : cmd.epitaph().trim();
        String email = cmd.requesterEmail() == null ? "" : cmd.requesterEmail().trim().toLowerCase();

        MemorialRequest req = new MemorialRequest();
        req.setTargetUserId(target.getId());
        req.setRequesterUserId(requesterId);
        req.setRequesterEmail(email);
        req.setRelationship(relationship);
        req.setRequestType(type);
        req.setReason(reason);
        req.setEvidenceMediaId(cmd.evidenceMediaId());
        req.setMemorialDate(cmd.memorialDate());
        req.setEpitaph(epitaph);
        req.setStatus("PENDING_APPROVAL");
        req.setReviewNote("");
        req.setEvidenceExpiresAt(cmd.evidenceMediaId() == null ? null : now.plusDays(retentionDays));
        req.setCreatedAt(now);
        req.setUpdatedAt(now);
        requestMapper.insert(req);

        String payload = "{\"memorialRequestId\":\"" + req.getId() + "\",\"requestType\":\"" + type + "\"}";
        AdminApprovalRequest approval = fourEyesApprovalService.submit(
                requesterId,
                "MEMORIAL_" + type,
                "USER",
                String.valueOf(target.getId()),
                payload,
                reason
        );
        req.setApprovalRequestId(approval.getId());
        req.setUpdatedAt(OffsetDateTime.now());
        requestMapper.updateById(req);

        if (auditLogService != null) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("requestId", String.valueOf(req.getId()));
            meta.put("approvalRequestId", String.valueOf(approval.getId()));
            meta.put("requestType", type);
            meta.put("relationship", relationship);
            auditLogService.record(requesterId, "MEMORIAL_REQUEST_SUBMITTED", "USER", target.getId(), meta);
        }
        return toView(req);
    }

    public List<MemorialRequestView> listRequests(String status) {
        LambdaQueryWrapper<MemorialRequest> q = new LambdaQueryWrapper<MemorialRequest>()
                .orderByDesc(MemorialRequest::getCreatedAt);
        if (status != null && !status.isBlank()) {
            q.eq(MemorialRequest::getStatus, status.trim().toUpperCase());
        }
        return requestMapper.selectList(q).stream().map(MemorialAccountService::toView).toList();
    }

    @Transactional
    public MemorialRequestView approveRequest(Long requestId, Long reviewerId, String note) {
        MemorialRequest req = loadPendingRequest(requestId);
        // Strictly enforces dual-admin (non-self) approval via FourEyesApprovalService
        fourEyesApprovalService.approve(req.getApprovalRequestId(), reviewerId, note);

        User target = userMapper.selectById(req.getTargetUserId());
        if (target == null || "DELETED".equals(target.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Target user not found");
        }
        OffsetDateTime now = OffsetDateTime.now();
        int currentVersion = target.getSecurityVersion() == null ? 0 : target.getSecurityVersion();

        if ("MEMORIALIZE".equals(req.getRequestType())) {
            target.setStatus(STATUS_MEMORIALIZED);
            target.setSecurityVersion(currentVersion + 1);
            target.setUpdatedAt(now);
            userMapper.updateById(target);
            refreshTokenService.revokeAllForUser(target.getId());
            if (authStateCache != null) {
                authStateCache.evictUser(target.getId());
            }

            UserMemorialProfile profile = new UserMemorialProfile();
            profile.setUserId(target.getId());
            profile.setMemorializedAt(now);
            profile.setMemorialDate(req.getMemorialDate());
            profile.setEpitaph(req.getEpitaph() == null ? "" : req.getEpitaph());
            profile.setLegacyContactUserId(req.getRequesterUserId());
            profile.setNoindex(configService.getBoolean("memorial.noindex_enabled"));
            profile.setApprovedByRequesterId(req.getRequesterUserId() == null ? reviewerId : req.getRequesterUserId());
            profile.setApprovedByReviewerId(reviewerId);
            profile.setApprovalRequestId(req.getApprovalRequestId());
            profile.setUpdatedAt(now);
            if (profileMapper.selectById(target.getId()) == null) {
                profileMapper.insert(profile);
            } else {
                profileMapper.updateById(profile);
            }

            if (auditLogService != null) {
                auditLogService.record(reviewerId, "ACCOUNT_MEMORIALIZED", "USER", target.getId(),
                        Map.of("requestId", String.valueOf(req.getId()),
                                "approvalRequestId", String.valueOf(req.getApprovalRequestId())));
            }
        } else {
            target.setStatus("ACTIVE");
            target.setSecurityVersion(currentVersion + 1);
            target.setUpdatedAt(now);
            userMapper.updateById(target);
            if (authStateCache != null) {
                authStateCache.evictUser(target.getId());
            }
            profileMapper.deleteById(target.getId());

            if (auditLogService != null) {
                auditLogService.record(reviewerId, "ACCOUNT_MEMORIAL_REVERSED", "USER", target.getId(),
                        Map.of("requestId", String.valueOf(req.getId()),
                                "approvalRequestId", String.valueOf(req.getApprovalRequestId())));
            }
        }

        req.setStatus("APPROVED");
        req.setReviewedBy(reviewerId);
        req.setReviewNote(note == null ? "" : note.trim());
        req.setUpdatedAt(now);
        requestMapper.updateById(req);
        return toView(req);
    }

    @Transactional
    public MemorialRequestView rejectRequest(Long requestId, Long reviewerId, String note) {
        MemorialRequest req = loadPendingRequest(requestId);
        fourEyesApprovalService.reject(req.getApprovalRequestId(), reviewerId, note);

        OffsetDateTime now = OffsetDateTime.now();
        req.setStatus("REJECTED");
        req.setReviewedBy(reviewerId);
        req.setReviewNote(note == null ? "" : note.trim());
        req.setUpdatedAt(now);
        requestMapper.updateById(req);

        if (auditLogService != null) {
            auditLogService.record(reviewerId, "MEMORIAL_REQUEST_REJECTED", "USER", req.getTargetUserId(),
                    Map.of("requestId", String.valueOf(req.getId()),
                            "approvalRequestId", String.valueOf(req.getApprovalRequestId())));
        }
        return toView(req);
    }

    private MemorialRequest loadPendingRequest(Long requestId) {
        MemorialRequest req = requestMapper.selectById(requestId);
        if (req == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Memorial request not found");
        }
        if (!"PENDING_APPROVAL".equals(req.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Memorial request is already " + req.getStatus());
        }
        if (req.getApprovalRequestId() == null) {
            throw new BusinessException(ErrorCode.CONFLICT, "Memorial request is missing linked four-eyes approval");
        }
        return req;
    }

    private void assertEnabled() {
        if (!configService.getBoolean("feature.memorial_account.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Memorial account feature is currently disabled");
        }
    }

    private static String normalizeType(String raw) {
        String s = (raw == null || raw.isBlank()) ? "MEMORIALIZE" : raw.trim().toUpperCase();
        if (!ALLOWED_REQUEST_TYPES.contains(s)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported memorial requestType: " + s);
        }
        return s;
    }

    private static String normalizeRelationship(String raw) {
        String s = (raw == null || raw.isBlank()) ? "FAMILY" : raw.trim().toUpperCase();
        if (!ALLOWED_RELATIONSHIPS.contains(s)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported relationship: " + s);
        }
        return s;
    }

    private static MemorialRequestView toView(MemorialRequest r) {
        return new MemorialRequestView(
                r.getId(),
                r.getTargetUserId(),
                r.getRequesterUserId(),
                r.getRequesterEmail(),
                r.getRelationship(),
                r.getRequestType(),
                r.getReason(),
                r.getEvidenceMediaId(),
                r.getMemorialDate(),
                r.getEpitaph(),
                r.getStatus(),
                r.getApprovalRequestId(),
                r.getReviewedBy(),
                r.getReviewNote(),
                r.getEvidenceExpiresAt(),
                r.getCreatedAt(),
                r.getUpdatedAt()
        );
    }

    public record SubmitRequestCmd(
            Long targetUserId,
            String requesterEmail,
            String relationship,
            String requestType,
            String reason,
            Long evidenceMediaId,
            LocalDate memorialDate,
            String epitaph
    ) {}

    public record PublicMemorialView(
            Long userId,
            String username,
            String nickname,
            Long avatarMediaId,
            Long bannerMediaId,
            OffsetDateTime memorializedAt,
            LocalDate memorialDate,
            String epitaph,
            boolean noindex,
            boolean allowTributeNotes
    ) {}

    public record MemorialRequestView(
            Long id,
            Long targetUserId,
            Long requesterUserId,
            String requesterEmail,
            String relationship,
            String requestType,
            String reason,
            Long evidenceMediaId,
            LocalDate memorialDate,
            String epitaph,
            String status,
            Long approvalRequestId,
            Long reviewedBy,
            String reviewNote,
            OffsetDateTime evidenceExpiresAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {}
}
