package com.fuzstar.backend.security.mfa;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.mfa.mapper.UserMfaTotpMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class MfaService {
    private static final String TOTP_USED_PREFIX = "fs:mfa:totp_used:";

    private final UserMfaTotpMapper totpMapper;
    private final RecoveryCodeService recoveryCodeService;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;
    @Autowired(required = false)
    private TotpSecretCipher totpSecretCipher;
    @Autowired(required = false)
    private StringRedisTemplate redis;
    @Autowired(required = false)
    private UserMapper userMapper;
    @Autowired(required = false)
    private PasswordEncoder passwordEncoder;

    public void requireStepUp(Long userId, String password, String totpCode) {
        boolean verified = false;
        if (totpCode != null && !totpCode.isBlank()) {
            verified = verifyLoginCode(userId, totpCode);
        }
        if (!verified && password != null && !password.isBlank()
                && userMapper != null && passwordEncoder != null) {
            User u = userMapper.selectById(userId);
            verified = u != null && u.getPasswordHash() != null
                    && passwordEncoder.matches(password, u.getPasswordHash());
        }
        if (!verified) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS,
                    "Step-up verification required (password or TOTP/recovery code)");
        }
    }

    @Autowired
    public MfaService(UserMfaTotpMapper totpMapper,
                      RecoveryCodeService recoveryCodeService,
                      DynamicConfigService configService,
                      @Autowired(required = false) AuditLogService auditLogService) {
        this.totpMapper = totpMapper;
        this.recoveryCodeService = recoveryCodeService;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    public boolean isTotpEnabled(Long userId) {
        if (!configService.getBoolean("feature.mfa_totp.enabled")) {
            return false;
        }
        UserMfaTotp row = totpMapper.selectById(userId);
        return row != null && Boolean.TRUE.equals(row.getEnabled());
    }

    public Map<String, Object> setupTotp(Long userId, String accountLabel) {
        if (!configService.getBoolean("feature.mfa_totp.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "TOTP MFA is currently disabled");
        }
        String secret = TotpUtil.generateSecretBase32(20);
        String stored = totpSecretCipher != null ? totpSecretCipher.encrypt(secret) : secret;
        String issuer = configService.getString("auth.totp.issuer");
        UserMfaTotp existing = totpMapper.selectById(userId);
        UserMfaTotp row = existing != null ? existing : new UserMfaTotp();
        row.setUserId(userId);
        row.setSecretBase32(stored);
        row.setEnabled(false);
        row.setUpdatedAt(OffsetDateTime.now());
        if (existing == null) {
            totpMapper.insert(row);
        } else {
            totpMapper.updateById(row);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("secretBase32", secret);
        res.put("otpAuthUri", TotpUtil.buildOtpAuthUri(issuer, accountLabel, secret));
        return res;
    }

    @Transactional
    public Map<String, Object> enableTotp(Long userId, String totpCode) {
        UserMfaTotp row = totpMapper.selectById(userId);
        if (row == null || row.getSecretBase32() == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "TOTP setup not initiated");
        }
        String plainSecret = decryptSecret(row.getSecretBase32());
        if (!verifyTotpWithReplayGuard(userId, plainSecret, totpCode)) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Invalid TOTP verification code");
        }
        OffsetDateTime now = OffsetDateTime.now();
        row.setEnabled(true);
        row.setVerifiedAt(now);
        row.setUpdatedAt(now);
        totpMapper.updateById(row);

        List<String> recoveryCodes = recoveryCodeService.regenerateBatch(userId);
        if (auditLogService != null) {
            auditLogService.record(userId, "MFA_TOTP_ENABLED", "USER", userId, Map.of());
        }
        return Map.of("enabled", true, "recoveryCodes", recoveryCodes);
    }

    public boolean verifyLoginCode(Long userId, String totpOrRecoveryCode) {
        UserMfaTotp row = totpMapper.selectById(userId);
        if (row == null || !Boolean.TRUE.equals(row.getEnabled())) {
            return false;
        }
        String plainSecret = decryptSecret(row.getSecretBase32());
        return verifyTotpWithReplayGuard(userId, plainSecret, totpOrRecoveryCode)
                || recoveryCodeService.verifyAndConsume(userId, totpOrRecoveryCode);
    }

    @Transactional
    public void disableTotp(Long userId, String totpOrRecoveryCode) {
        UserMfaTotp row = totpMapper.selectById(userId);
        if (row == null || !Boolean.TRUE.equals(row.getEnabled())) {
            return;
        }
        String plainSecret = decryptSecret(row.getSecretBase32());
        boolean ok = verifyTotpWithReplayGuard(userId, plainSecret, totpOrRecoveryCode)
                || recoveryCodeService.verifyAndConsume(userId, totpOrRecoveryCode);
        if (!ok) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Invalid TOTP or recovery code");
        }
        row.setEnabled(false);
        row.setUpdatedAt(OffsetDateTime.now());
        totpMapper.updateById(row);
        if (auditLogService != null) {
            auditLogService.record(userId, "MFA_TOTP_DISABLED", "USER", userId, Map.of());
        }
    }

    public Map<String, Object> status(Long userId) {
        UserMfaTotp row = totpMapper.selectById(userId);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totpEnabled", row != null && Boolean.TRUE.equals(row.getEnabled()));
        res.put("verifiedAt", row == null ? null : row.getVerifiedAt());
        res.put("recoveryCodes", recoveryCodeService.status(userId));
        return res;
    }

    private String decryptSecret(String stored) {
        return totpSecretCipher != null ? totpSecretCipher.decrypt(stored) : stored;
    }

    private boolean verifyTotpWithReplayGuard(Long userId, String plainSecret, String code) {
        long now = Instant.now().getEpochSecond();
        long step = TotpUtil.matchStep(plainSecret, code, now, 1);
        if (step < 0) {
            return false;
        }
        if (redis != null) {
            String key = TOTP_USED_PREFIX + userId + ":" + step;
            // Keep the marker long enough to cover the whole +/-1 acceptance window.
            Boolean fresh = redis.opsForValue().setIfAbsent(key, "1", Duration.ofSeconds(120));
            if (!Boolean.TRUE.equals(fresh)) {
                return false; // Prevent TOTP replay across adjacent time-step windows
            }
        }
        return true;
    }
}
