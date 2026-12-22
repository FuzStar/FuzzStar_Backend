package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.social.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Redis-backed opaque Refresh Token with atomic Lua rotation, replay detection (Token Family),
 * online device metadata, and security alert notifications.
 */
@Service
public class RefreshTokenService {
    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final String TOKEN_PREFIX = "fs:rt:tok:";
    private static final String FAMILY_PREFIX = "fs:rt:fam:";
    private static final String FAMILY_META_PREFIX = "fs:rt:fammeta:";
    private static final String USER_FAMS_PREFIX = "fs:rt:ufams:";

    /**
     * Atomic check-and-rotate script. Eliminates the concurrent-rotation race where two
     * requests both observe ACTIVE before either marks the token ROTATED.
     * Returns {state, userId, familyId, deviceHash} where state is OK / MISSING / FAMILY_REVOKED / REPLAY.
     */
    private static final DefaultRedisScript<List> ROTATE_SCRIPT = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local status = redis.call('HGET', key, 'status')
            if not status then
              return {'MISSING', '', '', ''}
            end
            local userId = redis.call('HGET', key, 'userId') or ''
            local familyId = redis.call('HGET', key, 'familyId') or ''
            local deviceHash = redis.call('HGET', key, 'deviceHash') or ''
            if status ~= 'ACTIVE' then
              return {'REPLAY', userId, familyId, deviceHash}
            end
            if redis.call('EXISTS', 'fs:rt:fam:' .. familyId) == 0 then
              return {'FAMILY_REVOKED', userId, familyId, deviceHash}
            end
            redis.call('HSET', key, 'status', 'ROTATED')
            redis.call('EXPIRE', key, tonumber(ARGV[1]))
            return {'OK', userId, familyId, deviceHash}
            """, List.class);

    private final StringRedisTemplate redis;
    private final DynamicConfigService configService;
    private final NotificationService notificationService;
    private final AuditLogService auditLogService;

    public RefreshTokenService(StringRedisTemplate redis, DynamicConfigService configService) {
        this(redis, configService, null, null);
    }

    @Autowired
    public RefreshTokenService(StringRedisTemplate redis,
                               DynamicConfigService configService,
                               NotificationService notificationService,
                               AuditLogService auditLogService) {
        this.redis = redis;
        this.configService = configService;
        this.notificationService = notificationService;
        this.auditLogService = auditLogService;
    }

    public IssuedRefreshToken issueNewFamily(Long userId, String deviceHash) {
        return issueNewFamily(userId, deviceHash, null);
    }

    public IssuedRefreshToken issueNewFamily(Long userId, String deviceHash, String deviceLabel) {
        String familyId = UUID.randomUUID().toString().replace("-", "");
        IssuedRefreshToken tok = storeToken(userId, familyId, deviceHash);
        long ttl = configService.getLong("auth.jwt.refresh_ttl_seconds");
        String now = Instant.now().toString();
        String metaKey = FAMILY_META_PREFIX + familyId;
        redis.opsForHash().putAll(metaKey, Map.of(
                "familyId", familyId,
                "deviceLabel", deviceLabel == null ? "Unknown device" : truncate(deviceLabel, 120),
                "createdAt", now,
                "lastUsedAt", now
        ));
        redis.expire(metaKey, Duration.ofSeconds(ttl));
        return tok;
    }

    public RotationResult rotate(String rawRefreshToken, String deviceHash) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid or expired refresh token");
        }
        String hash = HashUtils.sha256Hex(rawRefreshToken);
        String tokenKey = TOKEN_PREFIX + hash;
        long ttl = configService.getLong("auth.jwt.refresh_ttl_seconds");
        List<?> result = redis.execute(ROTATE_SCRIPT, List.of(tokenKey), String.valueOf(ttl));
        String state = (result == null || result.isEmpty()) ? "MISSING" : String.valueOf(result.get(0));
        if ("MISSING".equals(state) || "FAMILY_REVOKED".equals(state)) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID,
                    "FAMILY_REVOKED".equals(state) ? "Session family revoked" : "Invalid or expired refresh token");
        }
        Long userId = Long.parseLong(String.valueOf(result.get(1)));
        String familyId = String.valueOf(result.get(2));
        String storedDevice = result.size() > 3 ? String.valueOf(result.get(3)) : "";
        if ("REPLAY".equals(state)) {
            log.warn("Refresh token replay detected for userId={} familyId={}", userId, familyId);
            revokeFamily(userId, familyId);
            if (auditLogService != null) {
                auditLogService.record(userId, "REFRESH_TOKEN_REPLAY", "SESSION_FAMILY", familyId, Map.of(), null);
            }
            if (notificationService != null) {
                try {
                    notificationService.notifyUser(userId, null, "SECURITY_ALERT", "SESSION_FAMILY", null,
                            Map.of("event", "REFRESH_TOKEN_REPLAY", "familyId", familyId));
                } catch (Exception e) {
                    log.warn("Failed to send replay alert notification for userId={}: {}", userId, e.getMessage());
                }
            }
            throw new BusinessException(ErrorCode.TOKEN_REUSE_DETECTED);
        }
        if (!"OK".equals(state)) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid or expired refresh token");
        }
        if (storedDevice != null && !storedDevice.isBlank() && deviceHash != null && !storedDevice.equals(deviceHash)) {
            log.info("Device fingerprint changed during refresh for userId={} familyId={}", userId, familyId);
        }
        redis.opsForHash().put(FAMILY_META_PREFIX + familyId, "lastUsedAt", Instant.now().toString());
        redis.expire(FAMILY_META_PREFIX + familyId, Duration.ofSeconds(ttl));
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
        redis.delete(FAMILY_META_PREFIX + familyId);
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

    public List<Map<String, String>> listSessionDetails(Long userId) {
        List<Map<String, String>> result = new ArrayList<>();
        for (String famId : listActiveFamilies(userId)) {
            Map<Object, Object> meta = redis.opsForHash().entries(FAMILY_META_PREFIX + famId);
            Map<String, String> row = new LinkedHashMap<>();
            row.put("familyId", famId);
            row.put("deviceLabel", String.valueOf(meta.getOrDefault("deviceLabel", "Unknown device")));
            row.put("createdAt", String.valueOf(meta.getOrDefault("createdAt", "")));
            row.put("lastUsedAt", String.valueOf(meta.getOrDefault("lastUsedAt", "")));
            result.add(row);
        }
        return result;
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

    private String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    public record IssuedRefreshToken(String token, String familyId, Instant expiresAt) {}
    public record RotationResult(Long userId, IssuedRefreshToken refreshToken) {}
}
