package com.fuzstar.backend.security.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.mapper.UserRefreshTokenMapper;
import com.fuzstar.backend.security.auth.mapper.UserSessionFamilyMapper;
import com.fuzstar.backend.security.auth.model.UserRefreshToken;
import com.fuzstar.backend.security.auth.model.UserSessionFamily;
import com.fuzstar.backend.social.service.NotificationService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Persistent Refresh Token service backed by Redis (fast atomic Lua rotation)
 * with PostgreSQL write-through & miss-fallback so backend or Redis restarts
 * never log users out.
 */
@Service
public class RefreshTokenService {
    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final String TOKEN_PREFIX = "fs:rt:tok:";
    private static final String FAMILY_PREFIX = "fs:rt:fam:";
    private static final String FAMILY_META_PREFIX = "fs:rt:fammeta:";
    private static final String USER_FAMS_PREFIX = "fs:rt:ufams:";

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

    @Autowired(required = false)
    private UserSessionFamilyMapper familyMapper;
    @Autowired(required = false)
    private UserRefreshTokenMapper tokenMapper;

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
        return issueNewFamily(userId, deviceHash, deviceLabel, null);
    }

    public IssuedRefreshToken issueNewFamily(Long userId, String deviceHash, String deviceLabel, String dpopJkt) {
        String familyId = UUID.randomUUID().toString().replace("-", "");
        long ttl = configService.getLong("auth.jwt.refresh_ttl_seconds");
        String label = deviceLabel == null ? "Unknown device" : truncate(deviceLabel, 120);
        String boundJkt = dpopJkt == null ? "" : dpopJkt.trim();
        OffsetDateTime nowOdt = OffsetDateTime.now();

        if (familyMapper != null) {
            UserSessionFamily fam = new UserSessionFamily();
            fam.setFamilyId(familyId);
            fam.setUserId(userId);
            fam.setDeviceHash(deviceHash == null ? "" : deviceHash);
            fam.setDeviceLabel(label);
            fam.setRevoked(false);
            fam.setDpopJkt(boundJkt);
            fam.setCreatedAt(nowOdt);
            fam.setLastUsedAt(nowOdt);
            fam.setExpiresAt(nowOdt.plusSeconds(ttl));
            familyMapper.insert(fam);
        }

        IssuedRefreshToken tok = storeToken(userId, familyId, deviceHash);
        String now = Instant.now().toString();
        String metaKey = FAMILY_META_PREFIX + familyId;
        redis.opsForHash().putAll(metaKey, Map.of(
                "familyId", familyId,
                "userId", String.valueOf(userId),
                "deviceLabel", label,
                "dpopJkt", boundJkt,
                "createdAt", now,
                "lastUsedAt", now
        ));
        redis.expire(metaKey, Duration.ofSeconds(ttl));
        return tok;
    }

    public RotationResult rotate(String rawRefreshToken, String deviceHash) {
        return rotate(rawRefreshToken, deviceHash, null);
    }

    public RotationResult rotate(String rawRefreshToken, String deviceHash, String dpopJkt) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid or expired refresh token");
        }
        String hash = HashUtils.sha256Hex(rawRefreshToken);
        String tokenKey = TOKEN_PREFIX + hash;
        long ttl = configService.getLong("auth.jwt.refresh_ttl_seconds");
        List<?> result = redis.execute(ROTATE_SCRIPT, List.of(tokenKey), String.valueOf(ttl));
        String state = (result == null || result.isEmpty()) ? "MISSING" : String.valueOf(result.get(0));

        if ("MISSING".equals(state)) {
            return rotateFromPostgresFallback(hash, deviceHash, ttl, dpopJkt);
        }
        if ("FAMILY_REVOKED".equals(state)) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Session family revoked");
        }
        Long userId = Long.parseLong(String.valueOf(result.get(1)));
        String familyId = String.valueOf(result.get(2));
        String storedDevice = result.size() > 3 ? String.valueOf(result.get(3)) : "";
        if ("REPLAY".equals(state)) {
            handleReplay(userId, familyId);
            throw new BusinessException(ErrorCode.TOKEN_REUSE_DETECTED);
        }
        if (!"OK".equals(state)) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid or expired refresh token");
        }
        assertDpopBindingMatches(familyId, dpopJkt);
        if (tokenMapper != null) {
            tokenMapper.markRotatedIfActive(hash);
        }
        touchFamily(familyId, ttl);
        if (storedDevice != null && !storedDevice.isBlank() && deviceHash != null && !storedDevice.equals(deviceHash)) {
            String policy = "LOG_ONLY";
            try {
                String configured = configService.getString("auth.refresh.on_device_change");
                if (configured != null && !configured.isBlank()) policy = configured.trim().toUpperCase();
            } catch (Exception ignored) {
                policy = "LOG_ONLY";
            }
            log.info("Device fingerprint changed during refresh for userId={} familyId={} policy={}", userId, familyId, policy);
            if ("REVOKE".equals(policy)) {
                revokeFamily(userId, familyId);
                if (auditLogService != null) {
                    auditLogService.record(userId, "REFRESH_DEVICE_CHANGED_REVOKED", "SESSION_FAMILY", familyId, Map.of(), null);
                }
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Session revoked due to device fingerprint change");
            }
            if ("ALERT".equals(policy)) {
                if (auditLogService != null) {
                    auditLogService.record(userId, "REFRESH_DEVICE_CHANGED", "SESSION_FAMILY", familyId, Map.of(), null);
                }
                if (notificationService != null) {
                    try {
                        notificationService.notifyUser(userId, null, "SECURITY_ALERT", "SESSION_FAMILY", null,
                                Map.of("event", "REFRESH_DEVICE_CHANGED", "familyId", familyId));
                    } catch (Exception e) {
                        log.warn("Failed to send device-change alert userId={}: {}", userId, e.getMessage());
                    }
                }
            }
        }
        IssuedRefreshToken next = storeToken(userId, familyId, deviceHash);
        return new RotationResult(userId, next);
    }

    private RotationResult rotateFromPostgresFallback(String tokenHash, String deviceHash, long ttl, String dpopJkt) {
        if (tokenMapper == null || familyMapper == null) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid or expired refresh token");
        }
        UserRefreshToken row = tokenMapper.selectById(tokenHash);
        if (row == null) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid or expired refresh token");
        }
        OffsetDateTime now = OffsetDateTime.now();
        if (row.getExpiresAt() == null || !row.getExpiresAt().isAfter(now)) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Refresh token expired");
        }
        UserSessionFamily fam = familyMapper.selectById(row.getFamilyId());
        if (fam == null || Boolean.TRUE.equals(fam.getRevoked())
                || fam.getExpiresAt() == null || !fam.getExpiresAt().isAfter(now)) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Session family revoked or expired");
        }
        String storedJkt = fam.getDpopJkt() == null ? "" : fam.getDpopJkt().trim();
        if (!storedJkt.isEmpty() && !storedJkt.equals(dpopJkt == null ? "" : dpopJkt.trim())) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "DPoP key thumbprint mismatch on refresh");
        }
        if (!"ACTIVE".equals(row.getStatus())) {
            handleReplay(row.getUserId(), row.getFamilyId());
            throw new BusinessException(ErrorCode.TOKEN_REUSE_DETECTED);
        }
        if (tokenMapper.markRotatedIfActive(tokenHash) != 1) {
            handleReplay(row.getUserId(), row.getFamilyId());
            throw new BusinessException(ErrorCode.TOKEN_REUSE_DETECTED);
        }
        // Re-warm Redis family metadata so subsequent calls hit fast path
        String metaKey = FAMILY_META_PREFIX + fam.getFamilyId();
        redis.opsForHash().putAll(metaKey, Map.of(
                "familyId", fam.getFamilyId(),
                "userId", String.valueOf(row.getUserId()),
                "deviceLabel", fam.getDeviceLabel() == null ? "Unknown device" : fam.getDeviceLabel(),
                "dpopJkt", storedJkt,
                "createdAt", fam.getCreatedAt() == null ? "" : fam.getCreatedAt().toInstant().toString(),
                "lastUsedAt", Instant.now().toString()
        ));
        redis.expire(metaKey, Duration.ofSeconds(ttl));
        touchFamily(fam.getFamilyId(), ttl);
        IssuedRefreshToken next = storeToken(row.getUserId(), row.getFamilyId(), deviceHash);
        return new RotationResult(row.getUserId(), next);
    }

    private void assertDpopBindingMatches(String familyId, String presentedJkt) {
        Object metaJkt = redis.opsForHash().get(FAMILY_META_PREFIX + familyId, "dpopJkt");
        String bound = metaJkt == null ? "" : String.valueOf(metaJkt).trim();
        if (bound.isEmpty() && familyMapper != null) {
            UserSessionFamily fam = familyMapper.selectById(familyId);
            if (fam != null && fam.getDpopJkt() != null) {
                bound = fam.getDpopJkt().trim();
            }
        }
        if (!bound.isEmpty() && !bound.equals(presentedJkt == null ? "" : presentedJkt.trim())) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "DPoP key thumbprint mismatch on refresh");
        }
    }

    private void handleReplay(Long userId, String familyId) {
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
    }

    private void touchFamily(String familyId, long ttl) {
        String nowStr = Instant.now().toString();
        redis.opsForHash().put(FAMILY_META_PREFIX + familyId, "lastUsedAt", nowStr);
        redis.expire(FAMILY_META_PREFIX + familyId, Duration.ofSeconds(ttl));
        if (familyMapper != null) {
            UserSessionFamily update = new UserSessionFamily();
            update.setFamilyId(familyId);
            update.setLastUsedAt(OffsetDateTime.now());
            update.setExpiresAt(OffsetDateTime.now().plusSeconds(ttl));
            familyMapper.updateById(update);
        }
    }

    public void revokeFamily(Long userId, String familyId) {
        if (!familyOwnedBy(userId, familyId)) {
            log.warn("Refusing to revoke session family not owned by userId={} familyId={}", userId, familyId);
            return;
        }
        revokeFamilyUnchecked(userId, familyId);
    }

    public void revokeFamilyForUser(Long userId, String familyId) {
        if (!familyOwnedBy(userId, familyId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Session does not belong to current user");
        }
        revokeFamilyUnchecked(userId, familyId);
    }

    public boolean revokeByRawToken(Long userId, String rawRefreshToken) {
        if (userId == null || rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return false;
        }
        String hash = HashUtils.sha256Hex(rawRefreshToken);
        Map<Object, Object> entries = redis.opsForHash().entries(TOKEN_PREFIX + hash);
        if (entries != null && !entries.isEmpty()) {
            String familyId = entries.get("familyId") == null ? null : String.valueOf(entries.get("familyId"));
            String tokenUserId = entries.get("userId") == null ? null : String.valueOf(entries.get("userId"));
            if (familyId == null || !String.valueOf(userId).equals(tokenUserId)) {
                return false;
            }
            revokeFamilyUnchecked(userId, familyId);
            return true;
        }
        if (tokenMapper != null) {
            UserRefreshToken row = tokenMapper.selectById(hash);
            if (row == null || !userId.equals(row.getUserId())) {
                return false;
            }
            if (!familyOwnedBy(userId, row.getFamilyId())) {
                return false;
            }
            revokeFamilyUnchecked(userId, row.getFamilyId());
            return true;
        }
        return false;
    }

    private boolean familyOwnedBy(Long userId, String familyId) {
        if (userId == null || familyId == null || familyId.isBlank()) {
            return userId == null;
        }
        Map<Object, Object> meta = redis.opsForHash().entries(FAMILY_META_PREFIX + familyId);
        if (meta != null && !meta.isEmpty()) {
            Object metaUid = meta.get("userId");
            if (metaUid != null) {
                return String.valueOf(userId).equals(String.valueOf(metaUid));
            }
        }
        if (familyMapper != null) {
            UserSessionFamily fam = familyMapper.selectById(familyId);
            return fam != null && userId.equals(fam.getUserId());
        }
        return true;
    }

    private void revokeFamilyUnchecked(Long userId, String familyId) {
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
        if (familyMapper != null) {
            familyMapper.markRevoked(familyId);
        }
        if (tokenMapper != null) {
            tokenMapper.revokeByFamily(familyId);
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
        if (familyMapper != null) {
            List<UserSessionFamily> dbFams = familyMapper.selectList(new LambdaQueryWrapper<UserSessionFamily>()
                    .eq(UserSessionFamily::getUserId, userId)
                    .eq(UserSessionFamily::getRevoked, false));
            for (UserSessionFamily f : dbFams) {
                if (tokenMapper != null) {
                    tokenMapper.revokeByFamily(f.getFamilyId());
                }
                redis.delete(FAMILY_PREFIX + f.getFamilyId());
                redis.delete(FAMILY_META_PREFIX + f.getFamilyId());
            }
            familyMapper.markAllRevokedForUser(userId);
        }
        redis.delete(ufKey);
    }

    public int revokeOtherFamilies(Long userId, String keepFamilyId) {
        int revoked = 0;
        for (String famId : listActiveFamilies(userId)) {
            if (keepFamilyId != null && keepFamilyId.equals(famId)) {
                continue;
            }
            revokeFamily(userId, famId);
            revoked++;
        }
        return revoked;
    }

    public List<String> listActiveFamilies(Long userId) {
        Set<String> fams = redis.opsForSet().members(USER_FAMS_PREFIX + userId);
        if (fams != null && !fams.isEmpty()) {
            return new ArrayList<>(fams);
        }
        if (familyMapper != null) {
            return familyMapper.selectList(new LambdaQueryWrapper<UserSessionFamily>()
                            .eq(UserSessionFamily::getUserId, userId)
                            .eq(UserSessionFamily::getRevoked, false)
                            .gt(UserSessionFamily::getExpiresAt, OffsetDateTime.now()))
                    .stream().map(UserSessionFamily::getFamilyId).toList();
        }
        return List.of();
    }

    public List<Map<String, String>> listSessionDetails(Long userId) {
        List<String> famIds = listActiveFamilies(userId);
        List<Map<String, String>> result = new ArrayList<>();
        for (String famId : famIds) {
            Map<Object, Object> meta = redis.opsForHash().entries(FAMILY_META_PREFIX + famId);
            if ((meta == null || meta.isEmpty()) && familyMapper != null) {
                UserSessionFamily f = familyMapper.selectById(famId);
                if (f != null && !Boolean.TRUE.equals(f.getRevoked())) {
                    Map<String, String> row = new LinkedHashMap<>();
                    row.put("familyId", famId);
                    row.put("deviceLabel", f.getDeviceLabel() == null ? "Unknown device" : f.getDeviceLabel());
                    row.put("createdAt", f.getCreatedAt() == null ? "" : f.getCreatedAt().toInstant().toString());
                    row.put("lastUsedAt", f.getLastUsedAt() == null ? "" : f.getLastUsedAt().toInstant().toString());
                    result.add(row);
                    continue;
                }
            }
            Map<String, String> row = new LinkedHashMap<>();
            row.put("familyId", famId);
            row.put("deviceLabel", String.valueOf(meta == null ? "Unknown device" : meta.getOrDefault("deviceLabel", "Unknown device")));
            row.put("createdAt", String.valueOf(meta == null ? "" : meta.getOrDefault("createdAt", "")));
            row.put("lastUsedAt", String.valueOf(meta == null ? "" : meta.getOrDefault("lastUsedAt", "")));
            result.add(row);
        }
        return result;
    }

    @Scheduled(cron = "0 30 3 * * *")
    @SchedulerLock(name = "cleanupExpiredSessionsJob", lockAtMostFor = "PT5M")
    public void cleanupExpiredSessions() {
        if (tokenMapper != null) tokenMapper.deleteExpired();
        if (familyMapper != null) familyMapper.deleteExpiredOrRevoked();
    }

    private IssuedRefreshToken storeToken(Long userId, String familyId, String deviceHash) {
        String raw = HashUtils.randomToken(48);
        String hash = HashUtils.sha256Hex(raw);
        long ttlSeconds = configService.getLong("auth.jwt.refresh_ttl_seconds");
        Duration ttl = Duration.ofSeconds(ttlSeconds);
        OffsetDateTime nowOdt = OffsetDateTime.now();

        if (tokenMapper != null && familyMapper != null) {
            UserRefreshToken row = new UserRefreshToken();
            row.setTokenHash(hash);
            row.setFamilyId(familyId);
            row.setUserId(userId);
            row.setStatus("ACTIVE");
            row.setDeviceHash(deviceHash == null ? "" : deviceHash);
            row.setIssuedAt(nowOdt);
            row.setExpiresAt(nowOdt.plusSeconds(ttlSeconds));
            tokenMapper.insert(row);
        }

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
