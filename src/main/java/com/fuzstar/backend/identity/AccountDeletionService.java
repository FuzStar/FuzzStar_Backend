package com.fuzstar.backend.identity;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.AuthStateCache;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.AccountDeletionRequestMapper;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.AccountDeletionRequest;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.EmailOtpService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Service
public class AccountDeletionService {

    private final AccountDeletionRequestMapper deletionMapper;
    private final UserMapper userMapper;
    private final DynamicConfigService configService;
    private final PasswordEncoder passwordEncoder;
    private final EmailOtpService emailOtpService;
    private final RefreshTokenService refreshTokenService;
    private final AuditLogService auditLogService;
    private final AuthStateCache authStateCache;

    public AccountDeletionService(AccountDeletionRequestMapper deletionMapper,
                                  UserMapper userMapper,
                                  DynamicConfigService configService,
                                  PasswordEncoder passwordEncoder,
                                  EmailOtpService emailOtpService,
                                  RefreshTokenService refreshTokenService) {
        this(deletionMapper, userMapper, configService, passwordEncoder, emailOtpService, refreshTokenService, null, null);
    }

    @Autowired
    public AccountDeletionService(AccountDeletionRequestMapper deletionMapper,
                                  UserMapper userMapper,
                                  DynamicConfigService configService,
                                  PasswordEncoder passwordEncoder,
                                  EmailOtpService emailOtpService,
                                  RefreshTokenService refreshTokenService,
                                  AuditLogService auditLogService,
                                  AuthStateCache authStateCache) {
        this.deletionMapper = deletionMapper;
        this.userMapper = userMapper;
        this.configService = configService;
        this.passwordEncoder = passwordEncoder;
        this.emailOtpService = emailOtpService;
        this.refreshTokenService = refreshTokenService;
        this.auditLogService = auditLogService;
        this.authStateCache = authStateCache;
    }

    public Map<String, Object> getDisclaimer() {
        return Map.of(
                "version", configService.getString("deletion.disclaimer_version"),
                "text", configService.getString("deletion.disclaimer_text"),
                "coolingOffDays", configService.getInt("deletion.cooling_off_days")
        );
    }

    @Transactional
    public AccountDeletionRequest requestDeletion(Long userId, String disclaimerVersion, boolean accepted,
                                                  String verifyMethod, String credential, String ip) {
        String currentVersion = configService.getString("deletion.disclaimer_version");
        if (!accepted || !currentVersion.equals(disclaimerVersion)) {
            throw new BusinessException(ErrorCode.DISCLAIMER_NOT_ACCEPTED);
        }
        User user = userMapper.selectById(userId);
        if (user == null || "DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        if ("MEMORIALIZED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_MEMORIALIZED);
        }
        if ("PENDING_DELETION".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Account is already in cooling-off period");
        }
        verifyIdentity(user, verifyMethod, credential);

        int coolingDays = configService.getInt("deletion.cooling_off_days");
        OffsetDateTime now = OffsetDateTime.now();

        AccountDeletionRequest req = new AccountDeletionRequest();
        req.setUserId(userId);
        req.setStatus("COOLING_OFF");
        req.setDisclaimerVersion(currentVersion);
        req.setDisclaimerAcceptedAt(now);
        req.setVerifiedBy(verifyMethod);
        req.setRequestedAt(now);
        req.setExecuteAfter(now.plusDays(coolingDays));
        req.setRequestIpHash(HashUtils.sha256Hex(ip));
        deletionMapper.insert(req);

        user.setStatus("PENDING_DELETION");
        user.setSecurityVersion(user.getSecurityVersion() + 1);
        user.setUpdatedAt(now);
        userMapper.updateById(user);
        if (authStateCache != null) authStateCache.evictUser(user.getId());
        refreshTokenService.revokeAllForUser(userId);
        if (auditLogService != null) {
            auditLogService.record(userId, "ACCOUNT_DELETION_REQUESTED", "USER", userId,
                    Map.of("disclaimerVersion", currentVersion, "verifiedBy", verifyMethod), req.getRequestIpHash());
        }
        return req;
    }

    @Transactional
    public void cancelDeletion(Long userId, String verifyMethod, String credential) {
        User user = userMapper.selectById(userId);
        if (user == null || !"PENDING_DELETION".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Account is not in cooling-off period");
        }
        verifyIdentity(user, verifyMethod, credential);

        AccountDeletionRequest req = deletionMapper.selectOne(new LambdaQueryWrapper<AccountDeletionRequest>()
                .eq(AccountDeletionRequest::getUserId, userId)
                .eq(AccountDeletionRequest::getStatus, "COOLING_OFF"));
        OffsetDateTime now = OffsetDateTime.now();
        if (req != null) {
            req.setStatus("CANCELLED");
            req.setCancelledAt(now);
            deletionMapper.updateById(req);
        }
        user.setStatus("ACTIVE");
        user.setUpdatedAt(now);
        userMapper.updateById(user);
        if (authStateCache != null) authStateCache.evictUser(user.getId());
    }

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    @Scheduled(fixedDelay = 300_000L)
    @SchedulerLock(name = "executeAccountDeletionsJob", lockAtMostFor = "PT5M")
    @Transactional
    public void executeDueDeletions() {
        OffsetDateTime now = OffsetDateTime.now();
        List<AccountDeletionRequest> due = deletionMapper.selectList(new LambdaQueryWrapper<AccountDeletionRequest>()
                .eq(AccountDeletionRequest::getStatus, "COOLING_OFF")
                .le(AccountDeletionRequest::getExecuteAfter, now));
        for (AccountDeletionRequest req : due) {
            User user = userMapper.selectById(req.getUserId());
            if (user != null && "PENDING_DELETION".equals(user.getStatus())) {
                user.setUsername("deleted_" + user.getId());
                user.setNickname("Deleted User");
                user.setEmail("deleted_" + user.getId() + "@invalid.local");
                user.setEmailVerified(false);
                user.setPhoneHash(null);
                user.setPasswordHash(null);
                user.setAvatarMediaId(null);
                user.setBannerMediaId(null);
                user.setBio("");
                user.setPronouns("");
                user.setRegion("");
                user.setCreatorRoles(List.of());
                user.setInterestTags(List.of());
                user.setPrimaryFursonaId(null);
                user.setBirthday(null);
                user.setShowBirthday(false);
                user.setExternalLinks("[]");
                user.setStatus("DELETED");
                user.setSecurityVersion(user.getSecurityVersion() + 1);
                user.setDeletedAt(now);
                user.setUpdatedAt(now);
                userMapper.updateById(user);
                if (authStateCache != null) authStateCache.evictUser(user.getId());
                refreshTokenService.revokeAllForUser(user.getId());
                if (jdbcTemplate != null) {
                    jdbcTemplate.update("DELETE FROM user_mfa_totp WHERE user_id = ?", user.getId());
                    jdbcTemplate.update("DELETE FROM user_recovery_codes WHERE user_id = ?", user.getId());
                    jdbcTemplate.update("DELETE FROM user_webauthn_credentials WHERE user_id = ?", user.getId());
                    jdbcTemplate.update("DELETE FROM user_password_history WHERE user_id = ?", user.getId());
                    jdbcTemplate.update(
                            "UPDATE artworks SET deleted_at = NOW() WHERE author_user_id = ? AND publish_status = 'DRAFT' AND deleted_at IS NULL",
                            user.getId());
                }
            }
            req.setStatus("COMPLETED");
            req.setCompletedAt(now);
            deletionMapper.updateById(req);
        }
    }

    private void verifyIdentity(User user, String method, String credential) {
        if ("PASSWORD".equals(method)) {
            if (user.getPasswordHash() == null || !passwordEncoder.matches(credential, user.getPasswordHash())) {
                throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
            }
        } else if ("EMAIL_OTP".equals(method)) {
            emailOtpService.verifyAndConsume(user.getEmail(), "DELETE_ACCOUNT", credential);
        } else {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported verification method: " + method);
        }
    }
}
