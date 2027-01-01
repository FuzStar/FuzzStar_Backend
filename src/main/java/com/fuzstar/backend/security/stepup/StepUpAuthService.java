package com.fuzstar.backend.security.stepup;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.mfa.MfaService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Step-up (sudo mode) re-authentication service for high-risk actions.
 * Verifies current password or TOTP code and grants a short-lived Redis marker.
 */
@Service
public class StepUpAuthService {
    private static final String KEY_PREFIX = "fs:stepup:";

    private final StringRedisTemplate redis;
    private final DynamicConfigService configService;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLogService;
    private final MfaService mfaService;

    public StepUpAuthService(StringRedisTemplate redis,
                             DynamicConfigService configService,
                             UserMapper userMapper,
                             PasswordEncoder passwordEncoder,
                             AuditLogService auditLogService,
                             MfaService mfaService) {
        this.redis = redis;
        this.configService = configService;
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.auditLogService = auditLogService;
        this.mfaService = mfaService;
    }

    public Map<String, Object> verifyAndGrant(Long userId, String password, String totpCode) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "User not found");
        }
        boolean verified = false;
        String method = "";
        if (password != null && !password.isBlank()) {
            if (user.getPasswordHash() != null && passwordEncoder.matches(password, user.getPasswordHash())) {
                verified = true;
                method = "PASSWORD";
            }
        }
        if (!verified && totpCode != null && !totpCode.isBlank() && mfaService != null) {
            if (mfaService.verifyLoginCode(userId, totpCode.trim())) {
                verified = true;
                method = "TOTP";
            }
        }
        if (!verified) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Step-up verification failed");
        }
        long ttlSeconds = Math.max(60L, configService.getLong("security.step_up.ttl_seconds"));
        Instant expiresAt = Instant.now().plusSeconds(ttlSeconds);
        redis.opsForValue().set(KEY_PREFIX + userId, method + ":" + expiresAt.getEpochSecond(), Duration.ofSeconds(ttlSeconds));
        if (auditLogService != null) {
            auditLogService.record(userId, "STEP_UP_GRANTED", "USER", String.valueOf(userId),
                    Map.of("method", method, "ttlSeconds", ttlSeconds));
        }
        return Map.of("granted", true, "method", method, "expiresAt", expiresAt.toString(), "ttlSeconds", ttlSeconds);
    }

    public boolean hasValidStepUp(Long userId) {
        if (!configService.getBoolean("security.step_up.enabled")) {
            return true;
        }
        if (userId == null) {
            return false;
        }
        String val = redis.opsForValue().get(KEY_PREFIX + userId);
        return val != null && !val.isBlank();
    }

    public void requireStepUp(Long userId) {
        if (!hasValidStepUp(userId)) {
            throw new BusinessException(ErrorCode.STEP_UP_REQUIRED);
        }
    }

    public boolean hasValidTotpStepUp(Long userId) {
        if (userId == null) {
            return false;
        }
        String val = redis.opsForValue().get(KEY_PREFIX + userId);
        return val != null && val.startsWith("TOTP:");
    }

    public void requireTotpStepUp(Long userId) {
        if (!hasValidTotpStepUp(userId)) {
            throw new BusinessException(ErrorCode.STEP_UP_REQUIRED,
                    "Recent TOTP step-up verification is required for this admin action");
        }
    }

    public void enforceIfConfigured(Long userId) {
        boolean enforce;
        try {
            enforce = configService.getBoolean("security.stepup.enforce_high_risk");
        } catch (Exception e) {
            enforce = false;
        }
        if (enforce) {
            requireStepUp(userId);
        }
    }

    public void revokeStepUp(Long userId) {
        if (userId != null) {
            redis.delete(KEY_PREFIX + userId);
        }
    }
}
