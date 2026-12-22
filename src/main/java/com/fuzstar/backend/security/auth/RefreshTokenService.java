package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Redis-backed opaque Refresh Token with rotation & replay detection (Token Family).
 * Only SHA-256 hashes of refresh tokens are persisted in Redis.
 */
@Service
public class RefreshTokenService {
    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final String TOKEN_PREFIX = "fs:rt:tok:";
    private static final String FAMILY_PREFIX = "fs:rt:fam:";
    private static final String USER_FAMS_PREFIX = "fs:rt:ufams:";

    private final StringRedisTemplate redis;
    private final DynamicConfigService configService;

    public RefreshTokenService(StringRedisTemplate redis, DynamicConfigService configService) {
        this.redis = redis;
        this.configService = configService;
    }

    public IssuedRefreshToken issueNewFamily(Long userId, String deviceHash) {
        String familyId = UUID.randomUUID().toString().replace("-", "");
        return storeToken(userId, familyId, deviceHash);
    }

    public RotationResult rotate(String rawRefreshToken, String deviceHash) {
        String hash = HashUtils.sha256Hex(rawRefreshToken);
        String tokenKey = TOKEN_PREFIX + hash;
        Map<Object, Object> entries = redis.opsForHash().entries(tokenKey);
        if (entries.isEmpty()) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid or expired refresh token");
        }
        String status = String.valueOf(entries.get("status"));
        String familyId = String.valueOf(entries.get("familyId"));
        Long userId = Long.parseLong(String.valueOf(entries.get("userId")));
        String storedDevice = String.valueOf(entries.get("deviceHash"));

        if (!"ACTIVE".equals(status)) {
            // Replay attack detected! Revoke entire family immediately.
            log.warn("Refresh token replay detected for userId={} familyId={}", userId, familyId);
            revokeFamily(userId, familyId);
            throw new BusinessException(ErrorCode.TOKEN_REUSE_DETECTED);
        }

        // Check family is still alive
        if (!Boolean.TRUE.equals(redis.hasKey(FAMILY_PREFIX + familyId))) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Session family revoked");
        }

        // Mark old token as ROTATED so reuse triggers family revocation
        redis.opsForHash().put(tokenKey, "status", "ROTATED");
        long ttl = configService.getLong("auth.jwt.refresh_ttl_seconds");
        redis.expire(tokenKey, Duration.ofSeconds(ttl));

        if (storedDevice != null && !storedDevice.isBlank() && deviceHash != null && !storedDevice.equals(deviceHash)) {
            log.info("Device fingerprint changed during refresh for userId={} familyId={}", userId, familyId);
        }

        IssuedRefreshToken next = storeToken(userId, familyId, deviceHash);
        return new RotationResult(userId, next);
    }

    public void revokeFamily(Long userId, String familyId) {
        String famKey = FAMILY_PREFIX + familyId;
        Set<String> tokenHashes = redis.opsForSet().members(famKey);
        if (tokenHashes != null) {
            for (String h : tokenHashes) {
                redis.delete(TOKEN_PREFIX + h);
            }
        }
        redis.delete(famKey);
        if (userId != null) {
            redis.opsForSet().remove(USER_FAMS_PREFIX + userId, familyId);
        }
    }

    public void revokeAllForUser(Long userId) {
        String ufKey = USER_FAMS_PREFIX + userId;
        Set<String> fams = redis.opsForSet().members(ufKey);
        if (fams != null) {
            for (String famId : fams) {
                revokeFamily(userId, famId);
            }
        }
        redis.delete(ufKey);
    }

    public List<String> listActiveFamilies(Long userId) {
        Set<String> fams = redis.opsForSet().members(USER_FAMS_PREFIX + userId);
        return fams == null ? List.of() : new ArrayList<>(fams);
    }

    private IssuedRefreshToken storeToken(Long userId, String familyId, String deviceHash) {
        String raw = HashUtils.randomToken(48);
        String hash = HashUtils.sha256Hex(raw);
        long ttlSeconds = configService.getLong("auth.jwt.refresh_ttl_seconds");
        Duration ttl = Duration.ofSeconds(ttlSeconds);

        String tokenKey = TOKEN_PREFIX + hash;
        Map<String, String> data = Map.of(
                "userId", String.valueOf(userId),
                "familyId", familyId,
                "status", "ACTIVE",
                "deviceHash", deviceHash == null ? "" : deviceHash,
                "issuedAt", Instant.now().toString()
        );
        redis.opsForHash().putAll(tokenKey, data);
        redis.expire(tokenKey, ttl);

        String famKey = FAMILY_PREFIX + familyId;
        redis.opsForSet().add(famKey, hash);
        redis.expire(famKey, ttl);

        String ufKey = USER_FAMS_PREFIX + userId;
        redis.opsForSet().add(ufKey, familyId);
        redis.expire(ufKey, ttl);

        return new IssuedRefreshToken(raw, familyId, Instant.now().plusSeconds(ttlSeconds));
    }

    public record IssuedRefreshToken(String token, String familyId, Instant expiresAt) {}
    public record RotationResult(Long userId, IssuedRefreshToken refreshToken) {}
}
