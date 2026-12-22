package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;

/**
 * Account-level progressive brute-force lockout stored in Redis.
 * Protects against distributed credential-stuffing attacks across rotating IPs.
 */
@Service
public class AccountLockoutService {
    private static final String FAIL_PREFIX = "fs:auth:fail:";
    private static final String LOCK_PREFIX = "fs:auth:lock:";

    private final StringRedisTemplate redis;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    @Autowired
    public AccountLockoutService(StringRedisTemplate redis,
                                 DynamicConfigService configService,
                                 @Autowired(required = false) AuditLogService auditLogService) {
        this.redis = redis;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    public void assertNotLocked(String identifier) {
        if (!configService.getBoolean("auth.lockout.enabled")) {
            return;
        }
        String key = LOCK_PREFIX + hashIdentifier(identifier);
        if (Boolean.TRUE.equals(redis.hasKey(key))) {
            throw new BusinessException(ErrorCode.RATE_LIMITED,
                    "Account temporarily locked due to repeated failed login attempts");
        }
    }

    public void recordFailure(String identifier) {
        if (!configService.getBoolean("auth.lockout.enabled")) {
            return;
        }
        String idHash = hashIdentifier(identifier);
        String failKey = FAIL_PREFIX + idHash;
        int maxFailures = Math.max(1, configService.getInt("auth.lockout.max_failures"));
        int windowSec = Math.max(60, configService.getInt("auth.lockout.window_seconds"));
        int baseLockSec = Math.max(30, configService.getInt("auth.lockout.base_lock_seconds"));

        Long count = redis.opsForValue().increment(failKey);
        if (count != null && count == 1L) {
            redis.expire(failKey, Duration.ofSeconds(windowSec));
        }
        if (count != null && count >= maxFailures) {
            long multiplier = Math.min(8L, 1L << Math.min(3, (int) (count - maxFailures)));
            long lockSeconds = baseLockSec * multiplier;
            redis.opsForValue().set(LOCK_PREFIX + idHash, "1", Duration.ofSeconds(lockSeconds));
            if (auditLogService != null) {
                auditLogService.record(null, "ACCOUNT_LOCKED", "AUTH", idHash,
                        Map.of("failures", count, "lockSeconds", lockSeconds));
            }
        }
    }

    public void clearFailures(String identifier) {
        String idHash = hashIdentifier(identifier);
        redis.delete(FAIL_PREFIX + idHash);
        redis.delete(LOCK_PREFIX + idHash);
    }

    private String hashIdentifier(String identifier) {
        String norm = identifier == null ? "" : identifier.trim().toLowerCase(Locale.ROOT);
        return HashUtils.sha256Hex(norm);
    }
}
