package com.fuzstar.backend.growth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.growth.mapper.CreatorVerificationMapper;
import com.fuzstar.backend.growth.model.CreatorVerification;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class CreatorVerificationService {

    private final CreatorVerificationMapper mapper;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    public CreatorVerificationService(CreatorVerificationMapper mapper,
                                      DynamicConfigService configService,
                                      AuditLogService auditLogService) {
        this.mapper = mapper;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public CreatorVerification issueChallenge(Long userId, String creatorType, String platform, String profileUrl) {
        if (!configService.getBoolean("verification.creator.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Creator verification is disabled");
        }
        String type = creatorType.trim().toUpperCase(Locale.ROOT);
        String plat = platform.trim().toUpperCase(Locale.ROOT);
        Set<String> allowedTypes = new HashSet<>(configService.getCsvList("verification.creator.allowed_types"));
        Set<String> allowedPlatforms = new HashSet<>(configService.getCsvList("verification.creator.allowed_platforms"));
        if (!allowedTypes.contains(type)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported creator type: " + type);
        }
        if (!allowedPlatforms.contains(plat)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported verification platform: " + plat);
        }
        validateHttpsUrl(profileUrl);

        int cooldownDays = Math.max(0, configService.getInt("verification.creator.reject_cooldown_days"));
        if (cooldownDays > 0) {
            CreatorVerification lastRejected = mapper.selectOne(new LambdaQueryWrapper<CreatorVerification>()
                    .eq(CreatorVerification::getUserId, userId)
                    .eq(CreatorVerification::getCreatorType, type)
                    .eq(CreatorVerification::getStatus, "REJECTED")
                    .orderByDesc(CreatorVerification::getReviewedAt)
                    .last("LIMIT 1"));
            if (lastRejected != null && lastRejected.getReviewedAt() != null
                    && lastRejected.getReviewedAt().plusDays(cooldownDays).isAfter(OffsetDateTime.now())) {
                throw new BusinessException(ErrorCode.RATE_LIMITED,
                        "Please wait " + cooldownDays + " days after rejection before re-applying");
            }
        }

        int ttlHours = Math.max(1, configService.getInt("verification.creator.challenge_ttl_hours"));
        String code = "FS-VERIFY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        OffsetDateTime now = OffsetDateTime.now();

        CreatorVerification row = new CreatorVerification();
        row.setUserId(userId);
        row.setCreatorType(type);
        row.setExternalPlatform(plat);
        row.setExternalProfileUrl(profileUrl.trim());
        row.setChallengeCode(code);
        row.setChallengeExpiresAt(now.plusHours(ttlHours));
        row.setProofMediaIds(List.of());
        row.setPortfolioUrls(List.of());
        row.setNote("");
        row.setStatus("CHALLENGE_ISSUED");
        row.setReviewNote("");
        row.setRevokeReason("");
        row.setCreatedAt(now);
        mapper.insert(row);
        return row;
    }

    @Transactional
    public CreatorVerification submitProof(Long id, Long userId, List<Long> proofMediaIds,
                                           List<String> portfolioUrls, String note) {
        CreatorVerification row = mapper.selectById(id);
        if (row == null || !row.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Verification ticket not found");
        }
        if (!"CHALLENGE_ISSUED".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Ticket cannot be submitted in status " + row.getStatus());
        }
        if (row.getChallengeExpiresAt() != null && row.getChallengeExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Verification challenge code has expired");
        }
        int minProof = Math.max(0, configService.getInt("verification.creator.min_proof_media"));
        List<Long> media = proofMediaIds == null ? List.of() : proofMediaIds;
        if (media.size() < minProof) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "At least " + minProof + " proof media IDs required");
        }
        row.setProofMediaIds(media);
        row.setPortfolioUrls(portfolioUrls == null ? List.of() : portfolioUrls);
        row.setNote(note == null ? "" : note.trim());
        row.setStatus("PENDING_REVIEW");
        mapper.updateById(row);
        return row;
    }

    @Transactional
    public CreatorVerification review(Long id, Long reviewerId, boolean approve, String note) {
        CreatorVerification row = mapper.selectById(id);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Verification ticket not found");
        }
        if (!"PENDING_REVIEW".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Ticket is not pending review");
        }
        row.setStatus(approve ? "APPROVED" : "REJECTED");
        row.setReviewerId(reviewerId);
        row.setReviewNote(note == null ? "" : note.trim());
        row.setReviewedAt(OffsetDateTime.now());
        mapper.updateById(row);
        if (auditLogService != null) {
            auditLogService.record(reviewerId, approve ? "CREATOR_VERIFIED" : "CREATOR_VERIFICATION_REJECTED",
                    "USER", String.valueOf(row.getUserId()),
                    Map.of("verificationId", String.valueOf(id), "creatorType", row.getCreatorType()));
        }
        return row;
    }

    @Transactional
    public CreatorVerification revoke(Long id, Long reviewerId, String reason) {
        CreatorVerification row = mapper.selectById(id);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Verification ticket not found");
        }
        row.setStatus("REVOKED");
        row.setReviewerId(reviewerId);
        row.setRevokeReason(reason == null ? "" : reason.trim());
        row.setRevokedAt(OffsetDateTime.now());
        mapper.updateById(row);
        if (auditLogService != null) {
            auditLogService.record(reviewerId, "CREATOR_VERIFICATION_REVOKED",
                    "USER", String.valueOf(row.getUserId()),
                    Map.of("verificationId", String.valueOf(id), "creatorType", row.getCreatorType()));
        }
        return row;
    }

    public List<CreatorVerification> listPending() {
        return mapper.selectList(new LambdaQueryWrapper<CreatorVerification>()
                .eq(CreatorVerification::getStatus, "PENDING_REVIEW")
                .orderByAsc(CreatorVerification::getCreatedAt));
    }

    public List<CreatorVerification> listApprovedBadges(Long userId) {
        return mapper.selectList(new LambdaQueryWrapper<CreatorVerification>()
                .eq(CreatorVerification::getUserId, userId)
                .eq(CreatorVerification::getStatus, "APPROVED"));
    }

    private void validateHttpsUrl(String url) {
        if (url == null || !url.trim().toLowerCase(Locale.ROOT).startsWith("https://")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "External profile URL must use HTTPS");
        }
    }
}
