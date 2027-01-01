package com.fuzstar.backend.penalty;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.AuthStateCache;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.penalty.mapper.PenaltyAppealMapper;
import com.fuzstar.backend.penalty.mapper.PenaltyPledgeMapper;
import com.fuzstar.backend.penalty.mapper.UserPenaltyMapper;
import com.fuzstar.backend.penalty.model.PenaltyAppeal;
import com.fuzstar.backend.penalty.model.PenaltyPledge;
import com.fuzstar.backend.penalty.model.UserPenalty;
import com.fuzstar.backend.security.auth.EmailOtpService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import com.fuzstar.backend.social.service.NotificationService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Full Penalty & Unban Engine.
 * Penalty types: BAN, MUTE, FORCE_OFFLINE, FEATURE_RESTRICTION.
 * Unban methods: VERIFICATION, PASSWORD_RESET, WAIT_EXPIRY, APPEAL, IRREVOCABLE, PLEDGE.
 */
@Service
public class PenaltyService {

    private final UserPenaltyMapper penaltyMapper;
    private final PenaltyAppealMapper appealMapper;
    private final PenaltyPledgeMapper pledgeMapper;
    private final UserMapper userMapper;
    private final RefreshTokenService refreshTokenService;
    private final EmailOtpService emailOtpService;
    private final PasswordEncoder passwordEncoder;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;
    private final AuthStateCache authStateCache;
    @Autowired(required = false)
    private ArtworkMapper artworkMapper;
    private static final Set<String> PENALTY_TYPES = Set.of("BAN", "MUTE", "FORCE_OFFLINE", "FEATURE_RESTRICTION");
    private static final Set<String> UNBAN_METHODS = Set.of(
            "VERIFICATION", "PASSWORD_RESET", "WAIT_EXPIRY", "APPEAL", "IRREVOCABLE", "PLEDGE");
    private static final Set<String> RESTRICTABLE_FEATURES = Set.of(
            "UPLOAD_MEDIA", "CREATE_ARTWORK", "COMMENT", "CREATE_FURSONA", "CREATE_FURSUIT", "FOLLOW", "CONVENTION_CHECKIN");

    public PenaltyService(UserPenaltyMapper penaltyMapper,
                          PenaltyAppealMapper appealMapper,
                          PenaltyPledgeMapper pledgeMapper,
                          UserMapper userMapper,
                          RefreshTokenService refreshTokenService,
                          EmailOtpService emailOtpService,
                          PasswordEncoder passwordEncoder,
                          DynamicConfigService configService) {
        this(penaltyMapper, appealMapper, pledgeMapper, userMapper, refreshTokenService,
                emailOtpService, passwordEncoder, configService, null, null, null);
    }

    @Autowired
    public PenaltyService(UserPenaltyMapper penaltyMapper,
                          PenaltyAppealMapper appealMapper,
                          PenaltyPledgeMapper pledgeMapper,
                          UserMapper userMapper,
                          RefreshTokenService refreshTokenService,
                          EmailOtpService emailOtpService,
                          PasswordEncoder passwordEncoder,
                          DynamicConfigService configService,
                          AuditLogService auditLogService,
                          NotificationService notificationService,
                          AuthStateCache authStateCache) {
        this.penaltyMapper = penaltyMapper;
        this.appealMapper = appealMapper;
        this.pledgeMapper = pledgeMapper;
        this.userMapper = userMapper;
        this.refreshTokenService = refreshTokenService;
        this.emailOtpService = emailOtpService;
        this.passwordEncoder = passwordEncoder;
        this.configService = configService;
        this.auditLogService = auditLogService;
        this.notificationService = notificationService;
        this.authStateCache = authStateCache;
    }

    @Transactional
    public UserPenalty issuePenalty(Long targetUserId, String penaltyType,
                                    List<String> restrictedFeatures, List<String> unbanMethods,
                                    String reason, String evidenceRef, OffsetDateTime expiresAt, Long operatorId) {
        return issuePenalty(targetUserId, penaltyType, restrictedFeatures, unbanMethods,
                reason, evidenceRef, expiresAt, operatorId, false);
    }

    @Transactional
    public UserPenalty issuePenalty(Long targetUserId, String penaltyType,
                                    List<String> restrictedFeatures, List<String> unbanMethods,
                                    String reason, String evidenceRef, OffsetDateTime expiresAt,
                                    Long operatorId, boolean hideRecentContent) {
        if (targetUserId == null || userMapper.selectById(targetUserId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Target user not found");
        }
        if (penaltyType == null || !PENALTY_TYPES.contains(penaltyType)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid penalty type");
        }
        List<String> cleanFeatures = restrictedFeatures == null ? List.of() : restrictedFeatures.stream().distinct().toList();
        if (!RESTRICTABLE_FEATURES.containsAll(cleanFeatures)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid restricted feature code");
        }
        List<String> cleanMethods = unbanMethods == null ? List.of() : unbanMethods.stream().distinct().toList();
        if (cleanMethods.isEmpty() || !UNBAN_METHODS.containsAll(cleanMethods)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid or empty unban methods");
        }
        if ("FEATURE_RESTRICTION".equals(penaltyType) && cleanFeatures.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Feature restriction requires restricted features");
        }
        UserPenalty penalty = new UserPenalty();
        penalty.setUserId(targetUserId);
        penalty.setPenaltyType(penaltyType);
        penalty.setRestrictedFeatures(cleanFeatures);
        penalty.setUnbanMethods(cleanMethods);
        penalty.setStatus("ACTIVE");
        penalty.setReason(reason);
        penalty.setEvidenceRef(evidenceRef == null ? "" : evidenceRef);
        penalty.setOperatorId(operatorId);
        penalty.setExpiresAt(expiresAt);
        penalty.setCreatedAt(OffsetDateTime.now());
        penalty.setUpdatedAt(OffsetDateTime.now());
        penaltyMapper.insert(penalty);

        if (authStateCache != null) authStateCache.evictPenalties(targetUserId);
        int hiddenArtworks = 0;
        if ("FORCE_OFFLINE".equals(penaltyType) || "BAN".equals(penaltyType)) {
            userMapper.incrementSecurityVersion(targetUserId);
            refreshTokenService.revokeAllForUser(targetUserId);
            if (authStateCache != null) authStateCache.evictUser(targetUserId);
        }
        if ("BAN".equals(penaltyType) && hideRecentContent) {
            hiddenArtworks = hideRecentArtworksForBannedUser(targetUserId);
        }
        if (auditLogService != null) {
            Map<String, Object> auditDetail = new LinkedHashMap<>();
            auditDetail.put("targetUserId", targetUserId);
            auditDetail.put("penaltyType", penaltyType);
            auditDetail.put("reason", reason);
            if (hideRecentContent) {
                auditDetail.put("hiddenArtworks", hiddenArtworks);
            }
            auditLogService.record(operatorId, "PENALTY_ISSUED", "USER_PENALTY", penalty.getId(),
                    auditDetail, null);
        }
        if (notificationService != null) {
            notificationService.notifyUser(targetUserId, operatorId, "PENALTY", "USER_PENALTY", penalty.getId(),
                    Map.of("penaltyType", penaltyType, "reason", reason));
        }
        return penalty;
    }

    public int hideRecentArtworksForBannedUser(Long targetUserId) {
        if (artworkMapper == null || targetUserId == null) {
            return 0;
        }
        int days = configService.getInt("penalty.ban.auto_hide_recent_days");
        if (days <= 0) {
            return 0;
        }
        OffsetDateTime now = OffsetDateTime.now();
        UpdateWrapper<Artwork> uw = new UpdateWrapper<>();
        uw.eq("author_user_id", targetUserId)
                .eq("visibility", "PUBLIC")
                .isNull("deleted_at")
                .ge("created_at", now.minusDays(days))
                .set("visibility", "PRIVATE")
                .set("updated_at", now);
        return artworkMapper.update(null, uw);
    }

    public List<UserPenalty> listMyPenalties(Long userId) {
        return penaltyMapper.selectList(new LambdaQueryWrapper<UserPenalty>()
                .eq(UserPenalty::getUserId, userId)
                .orderByDesc(UserPenalty::getCreatedAt));
    }

    public Map<String, String> getPledgeTemplate() {
        return Map.of(
                "version", configService.getString("penalty.pledge.version"),
                "template", configService.getString("penalty.pledge.template"),
                "requiredPhrase", configService.getString("penalty.pledge.require_exact_phrase")
        );
    }

    @Transactional
    public UserPenalty unbanByVerification(Long penaltyId, Long userId, String otpCode) {
        UserPenalty p = loadActiveOwnedPenalty(penaltyId, userId);
        assertMethodAllowed(p, "VERIFICATION");
        User user = userMapper.selectById(userId);
        emailOtpService.verifyAndConsume(user.getEmail(), "UNBAN_VERIFY", otpCode);
        return lift(p, "VERIFICATION", null);
    }

    @Transactional
    public UserPenalty unbanByPasswordReset(Long penaltyId, Long userId, String otpCode, String newPassword) {
        UserPenalty p = loadActiveOwnedPenalty(penaltyId, userId);
        assertMethodAllowed(p, "PASSWORD_RESET");
        int minLen = configService.getInt("auth.password.min_length");
        int maxLen = configService.getInt("auth.password.max_length");
        if (newPassword.length() < minLen || newPassword.length() > maxLen) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid password length");
        }
        User user = userMapper.selectById(userId);
        emailOtpService.verifyAndConsume(user.getEmail(), "PASSWORD_RESET", otpCode);
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setSecurityVersion(user.getSecurityVersion() + 1);
        user.setUpdatedAt(OffsetDateTime.now());
        userMapper.updateById(user);
        refreshTokenService.revokeAllForUser(userId);
        return lift(p, "PASSWORD_RESET", null);
    }

    @Transactional
    public UserPenalty unbanByPledge(Long penaltyId, Long userId, String pledgeVersion, String signedText, String ip) {
        UserPenalty p = loadActiveOwnedPenalty(penaltyId, userId);
        assertMethodAllowed(p, "PLEDGE");
        String currentVersion = configService.getString("penalty.pledge.version");
        String requiredPhrase = configService.getString("penalty.pledge.require_exact_phrase");
        if (!currentVersion.equals(pledgeVersion) || !requiredPhrase.equals(signedText.trim())) {
            throw new BusinessException(ErrorCode.DISCLAIMER_NOT_ACCEPTED,
                    "Pledge version mismatch or required phrase not matched");
        }
        PenaltyPledge pledge = new PenaltyPledge();
        pledge.setPenaltyId(penaltyId);
        pledge.setUserId(userId);
        pledge.setPledgeVersion(currentVersion);
        pledge.setPledgeContentSnapshot(configService.getString("penalty.pledge.template"));
        pledge.setSignedText(signedText.trim());
        pledge.setIpHash(HashUtils.sha256Hex(ip));
        pledge.setSignedAt(OffsetDateTime.now());
        pledgeMapper.insert(pledge);

        return lift(p, "PLEDGE", null);
    }

    @Transactional
    public PenaltyAppeal submitAppeal(Long penaltyId, Long userId, String content) {
        UserPenalty p = loadActiveOwnedPenalty(penaltyId, userId);
        assertMethodAllowed(p, "APPEAL");
        PenaltyAppeal appeal = new PenaltyAppeal();
        appeal.setPenaltyId(penaltyId);
        appeal.setUserId(userId);
        appeal.setAppealContent(content);
        appeal.setStatus("PENDING");
        appeal.setCreatedAt(OffsetDateTime.now());
        appealMapper.insert(appeal);
        return appeal;
    }

    @Transactional
    public PenaltyAppeal reviewAppeal(Long appealId, boolean approve, String reviewNote, Long reviewerId) {
        PenaltyAppeal appeal = appealMapper.selectById(appealId);
        if (appeal == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Appeal not found");
        }
        if (!"PENDING".equals(appeal.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Appeal has already been reviewed");
        }
        appeal.setStatus(approve ? "APPROVED" : "REJECTED");
        appeal.setReviewerId(reviewerId);
        appeal.setReviewNote(reviewNote == null ? "" : reviewNote);
        appeal.setReviewedAt(OffsetDateTime.now());
        appealMapper.updateById(appeal);

        if (approve) {
            UserPenalty p = penaltyMapper.selectById(appeal.getPenaltyId());
            if (p != null && "ACTIVE".equals(p.getStatus())) {
                lift(p, "APPEAL", reviewerId);
            }
        }
        return appeal;
    }

    @Transactional
    public UserPenalty adminLift(Long penaltyId, Long operatorId) {
        UserPenalty p = penaltyMapper.selectById(penaltyId);
        if (p == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Penalty not found");
        }
        return lift(p, "ADMIN_LIFT", operatorId);
    }

    @Scheduled(fixedDelay = 60_000L)
    @SchedulerLock(name = "expirePenaltiesJob", lockAtMostFor = "PT2M")
    public void expirePenaltiesJob() {
        penaltyMapper.markExpiredPenalties();
        if (authStateCache != null) authStateCache.evictAllPenalties();
    }

    private UserPenalty loadActiveOwnedPenalty(Long penaltyId, Long userId) {
        UserPenalty p = penaltyMapper.selectById(penaltyId);
        if (p == null || !p.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Penalty not found");
        }
        if (!"ACTIVE".equals(p.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Penalty is no longer active");
        }
        if (p.getUnbanMethods() != null && p.getUnbanMethods().contains("IRREVOCABLE")) {
            throw new BusinessException(ErrorCode.PENALTY_IRREVOCABLE);
        }
        return p;
    }

    private void assertMethodAllowed(UserPenalty p, String method) {
        if (p.getUnbanMethods() == null || !p.getUnbanMethods().contains(method)) {
            throw new BusinessException(ErrorCode.PENALTY_METHOD_NOT_ALLOWED,
                    "Method " + method + " is not enabled for this penalty");
        }
    }

    private UserPenalty lift(UserPenalty p, String method, Long operatorId) {
        OffsetDateTime now = OffsetDateTime.now();
        p.setStatus("LIFTED");
        p.setLiftedByMethod(method);
        p.setLiftedByOperatorId(operatorId);
        p.setLiftedAt(now);
        p.setUpdatedAt(now);
        penaltyMapper.updateById(p);
        if (authStateCache != null) authStateCache.evictPenalties(p.getUserId());
        return p;
    }
}
