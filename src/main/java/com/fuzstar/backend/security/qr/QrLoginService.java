package com.fuzstar.backend.security.qr;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.AuthService;
import com.fuzstar.backend.security.dpop.DpopProofService;
import com.fuzstar.backend.security.mfa.MfaService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class QrLoginService {

    static final String KEY_PREFIX = "fs:qr:";
    private static final String IP_COUNT_PREFIX = "fs:qr:ip:";

    private static final DefaultRedisScript<String> CONSUME_CONFIRMED = new DefaultRedisScript<>(
            "if redis.call('HGET', KEYS[1], 'status') == 'CONFIRMED' " +
                    "and redis.call('HGET', KEYS[1], 'pollSecretHash') == ARGV[1] then " +
                    "local uid = redis.call('HGET', KEYS[1], 'userId'); " +
                    "redis.call('DEL', KEYS[1]); " +
                    "return uid; " +
                    "else return nil end",
            String.class);

    private final StringRedisTemplate redis;
    private final DynamicConfigService configService;
    private final UserMapper userMapper;
    private final AuthService authService;
    private final QrSseHub sseHub;
    @Autowired(required = false)
    private AuditLogService auditLogService;
    @Autowired(required = false)
    private MfaService mfaService;
    @Autowired(required = false)
    private DpopProofService dpopProofService;

    public QrLoginService(StringRedisTemplate redis,
                          DynamicConfigService configService,
                          UserMapper userMapper,
                          AuthService authService,
                          QrSseHub sseHub) {
        this.redis = redis;
        this.configService = configService;
        this.userMapper = userMapper;
        this.authService = authService;
        this.sseHub = sseHub;
    }

    public void setAuditLogService(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    public void setMfaService(MfaService mfaService) {
        this.mfaService = mfaService;
    }

    public void setDpopProofService(DpopProofService dpopProofService) {
        this.dpopProofService = dpopProofService;
    }

    public CreateQrResponse create(String userAgent, String clientIp) {
        assertEnabled();
        int ttlSeconds = Math.max(30, Math.min(600, configService.getInt("auth.qr.ttl_seconds")));
        int maxPerIp = Math.max(1, configService.getInt("auth.qr.max_active_per_ip"));
        String ipKey = IP_COUNT_PREFIX + HashUtils.sha256Hex(clientIp == null ? "unknown" : clientIp);
        Long count = redis.opsForValue().increment(ipKey);
        if (count != null && count == 1L) {
            redis.expire(ipKey, Duration.ofSeconds(ttlSeconds));
        }
        if (count != null && count > maxPerIp) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Too many active QR login requests from this IP");
        }

        String qrId = HashUtils.randomToken(16);
        String pollSecret = HashUtils.randomToken(32);
        String pollSecretHash = HashUtils.sha256Hex(pollSecret);
        boolean requireConfirmCode = configService.getBoolean("auth.qr.require_confirm_code");
        int confirmCodeLen = clampConfirmCodeLength(configService.getInt("auth.qr.confirm_code_length"));
        String confirmCode = requireConfirmCode ? HashUtils.randomNumericCode(confirmCodeLen) : "";
        int pollIntervalMs = Math.max(500, Math.min(10_000, configService.getInt("auth.qr.poll_interval_ms")));
        String prefix = configService.getString("auth.qr.deep_link_prefix");
        if (prefix == null || prefix.isBlank()) {
            prefix = "fuzzstar://qr-login";
        }
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(ttlSeconds);

        Map<String, String> state = new LinkedHashMap<>();
        state.put("status", "PENDING");
        state.put("pollSecretHash", pollSecretHash);
        state.put("confirmCode", confirmCode);
        state.put("pcUserAgent", summarizeUserAgent(userAgent));
        state.put("pcMaskedIp", maskIp(clientIp));
        state.put("createdAt", now.toString());
        state.put("expiresAt", expiresAt.toString());
        String key = KEY_PREFIX + qrId;
        redis.opsForHash().putAll(key, state);
        redis.expire(key, Duration.ofSeconds(ttlSeconds));

        String qrPayload = prefix + "?qrId=" + qrId;
        return new CreateQrResponse(qrId, qrPayload, pollSecret,
                requireConfirmCode ? confirmCode : null,
                requireConfirmCode, confirmCodeLen, expiresAt, pollIntervalMs);
    }

    public Map<String, Object> getStatus(String qrId, String pollSecret) {
        assertEnabled();
        Map<Object, Object> state = redis.opsForHash().entries(KEY_PREFIX + normalizeQrId(qrId));
        if (state == null || state.isEmpty()) {
            return Map.of("qrId", qrId, "status", "EXPIRED");
        }
        verifyPollSecret(state, pollSecret);
        return buildPublicStatus(qrId, state);
    }

    public SseEmitter subscribeEvents(String qrId, String pollSecret) {
        assertEnabled();
        String normId = normalizeQrId(qrId);
        Map<Object, Object> state = redis.opsForHash().entries(KEY_PREFIX + normId);
        Map<String, Object> initial;
        if (state == null || state.isEmpty()) {
            initial = Map.of("qrId", normId, "status", "EXPIRED");
        } else {
            verifyPollSecret(state, pollSecret);
            initial = buildPublicStatus(normId, state);
        }
        return sseHub.subscribe(normId, initial);
    }

    public Map<String, Object> scan(String qrId, Long userId) {
        assertEnabled();
        String normId = normalizeQrId(qrId);
        String key = KEY_PREFIX + normId;
        Map<Object, Object> state = redis.opsForHash().entries(key);
        if (state == null || state.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "QR code expired or not found");
        }
        String currentStatus = str(state.get("status"));
        if (!"PENDING".equals(currentStatus)) {
            throw new BusinessException(ErrorCode.CONFLICT, "QR code already scanned or completed");
        }
        User user = requireActiveUser(userId);
        int scannedTtl = Math.max(15, Math.min(300, configService.getInt("auth.qr.scanned_ttl_seconds")));
        String maskedNick = maskNickname(user.getNickname());
        Map<String, String> patch = new LinkedHashMap<>();
        patch.put("status", "SCANNED");
        patch.put("userId", String.valueOf(userId));
        patch.put("maskedNickname", maskedNick);
        patch.put("avatarMediaId", user.getAvatarMediaId() == null ? "" : String.valueOf(user.getAvatarMediaId()));
        redis.opsForHash().putAll(key, patch);
        redis.expire(key, Duration.ofSeconds(scannedTtl));

        Map<String, Object> ssePayload = new LinkedHashMap<>();
        ssePayload.put("qrId", normId);
        ssePayload.put("status", "SCANNED");
        ssePayload.put("maskedNickname", maskedNick);
        ssePayload.put("avatarMediaId", user.getAvatarMediaId());
        sseHub.push(normId, ssePayload);

        boolean requireConfirmCode = configService.getBoolean("auth.qr.require_confirm_code");
        int confirmCodeLen = clampConfirmCodeLength(configService.getInt("auth.qr.confirm_code_length"));
        boolean requireStepUp = configService.getBoolean("auth.qr.require_step_up");
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("qrId", normId);
        res.put("status", "SCANNED");
        res.put("pcUserAgent", str(state.get("pcUserAgent")));
        res.put("pcMaskedIp", str(state.get("pcMaskedIp")));
        res.put("createdAt", str(state.get("createdAt")));
        res.put("requireConfirmCode", requireConfirmCode);
        res.put("confirmCodeLength", confirmCodeLen);
        res.put("requireStepUp", requireStepUp);
        return res;
    }

    public void confirm(String qrId, Long userId, String confirmCode, String password, String totpCode) {
        assertEnabled();
        String normId = normalizeQrId(qrId);
        String key = KEY_PREFIX + normId;
        Map<Object, Object> state = redis.opsForHash().entries(key);
        if (state == null || state.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "QR code expired or not found");
        }
        if (!"SCANNED".equals(str(state.get("status")))) {
            throw new BusinessException(ErrorCode.CONFLICT, "QR code must be scanned before confirmation");
        }
        if (!String.valueOf(userId).equals(str(state.get("userId")))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the user who scanned this QR code can confirm it");
        }
        requireActiveUser(userId);

        if (configService.getBoolean("auth.qr.require_confirm_code")) {
            String expected = str(state.get("confirmCode"));
            String supplied = confirmCode == null ? "" : confirmCode.trim();
            if (expected.isEmpty() || !constantTimeEquals(expected, supplied)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid QR confirmation code");
            }
        }
        if (configService.getBoolean("auth.qr.require_step_up")) {
            if (mfaService == null) {
                throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Step-up verification service unavailable");
            }
            mfaService.requireStepUp(userId, password, totpCode);
        }

        int scannedTtl = Math.max(15, Math.min(300, configService.getInt("auth.qr.scanned_ttl_seconds")));
        redis.opsForHash().put(key, "status", "CONFIRMED");
        redis.expire(key, Duration.ofSeconds(scannedTtl));
        sseHub.push(normId, Map.of("qrId", normId, "status", "CONFIRMED"));
        if (auditLogService != null) {
            auditLogService.record(userId, "QR_LOGIN_CONFIRMED", "QR_SESSION", normId, Map.of());
        }
    }

    public void cancel(String qrId, Long userId) {
        assertEnabled();
        String normId = normalizeQrId(qrId);
        String key = KEY_PREFIX + normId;
        Map<Object, Object> state = redis.opsForHash().entries(key);
        if (state == null || state.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "QR code expired or not found");
        }
        if (!"SCANNED".equals(str(state.get("status")))
                || !String.valueOf(userId).equals(str(state.get("userId")))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the user who scanned this QR code can cancel it");
        }
        redis.opsForHash().put(key, "status", "CANCELLED");
        redis.expire(key, Duration.ofSeconds(30));
        sseHub.push(normId, Map.of("qrId", normId, "status", "CANCELLED"));
        if (auditLogService != null) {
            auditLogService.record(userId, "QR_LOGIN_CANCELLED", "QR_SESSION", normId, Map.of());
        }
    }

    public AuthService.TokenPairResponse exchange(String qrId, String pollSecret, String userAgent) {
        return exchangeWithDpop(qrId, pollSecret, userAgent, null, null, null);
    }

    public AuthService.TokenPairResponse exchangeWithDpop(String qrId,
                                                          String pollSecret,
                                                          String userAgent,
                                                          String dpopHeader,
                                                          String httpMethod,
                                                          String requestUri) {
        assertEnabled();
        String dpopJkt = resolveDpopJkt(dpopHeader, httpMethod, requestUri);
        String normId = normalizeQrId(qrId);
        String suppliedHash = HashUtils.sha256Hex(pollSecret == null ? "" : pollSecret.trim());
        String uidStr = redis.execute(CONSUME_CONFIRMED, List.of(KEY_PREFIX + normId), suppliedHash);
        if (uidStr == null || uidStr.isBlank()) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "QR session is not confirmed or secret is invalid");
        }
        Long userId;
        try {
            userId = Long.parseLong(uidStr);
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid QR session user");
        }
        User user = requireActiveUser(userId);
        AuthService.TokenPairResponse pair = (dpopJkt == null)
                ? authService.issueLoginPairForUser(user, userAgent, "LOGIN_QR")
                : authService.withDpop(dpopJkt, () -> authService.issueLoginPairForUser(user, userAgent, "LOGIN_QR"));
        sseHub.push(normId, Map.of("qrId", normId, "status", "CONSUMED"));
        return pair;
    }

    public Map<String, Object> getStatus(String qrId, String headerSecret, String querySecret) {
        return getStatus(qrId, resolveSecret(headerSecret, querySecret));
    }

    public SseEmitter subscribeEvents(String qrId, String headerSecret, String querySecret) {
        return subscribeEvents(qrId, resolveSecret(headerSecret, querySecret));
    }

    public AuthService.TokenPairResponse exchangeRequest(String qrId,
                                                         String headerSecret,
                                                         String bodySecret,
                                                         String userAgent,
                                                         String dpopHeader,
                                                         String httpMethod,
                                                         String requestUri) {
        return exchangeWithDpop(qrId, resolveSecret(headerSecret, bodySecret), userAgent, dpopHeader, httpMethod, requestUri);
    }

    public RefreshCookieSpec resolveRefreshCookieSpec() {
        if (!"COOKIE_AND_BODY".equalsIgnoreCase(configService.getString("auth.refresh.transport_mode"))) {
            return null;
        }
        String rawSameSite = configService.getString("auth.refresh.cookie_same_site");
        String sameSite = "Strict".equalsIgnoreCase(rawSameSite) ? "Strict"
                : ("None".equalsIgnoreCase(rawSameSite) ? "None" : "Lax");
        boolean secure = configService.getBoolean("auth.refresh.cookie_secure") || "None".equals(sameSite);
        String rawName = configService.getString("auth.refresh.cookie_name");
        String name = (rawName != null && rawName.matches("^[A-Za-z0-9_-]{1,64}$")) ? rawName : "fs_refresh_token";
        long maxAgeSeconds = configService.getLong("auth.jwt.refresh_ttl_seconds");
        return new RefreshCookieSpec(name, secure, sameSite, Duration.ofSeconds(maxAgeSeconds));
    }

    private String resolveDpopJkt(String dpopHeader, String httpMethod, String requestUri) {
        if (dpopProofService == null || httpMethod == null || requestUri == null) {
            return null;
        }
        String mode = dpopProofService.resolveMode();
        if ("DISABLED".equalsIgnoreCase(mode)) {
            return null;
        }
        boolean hasProof = dpopHeader != null && !dpopHeader.isBlank();
        if (!hasProof && !"REQUIRED".equalsIgnoreCase(mode)) {
            return null;
        }
        return dpopProofService.verifyProofAndExtractJkt(dpopHeader, httpMethod, requestUri, null);
    }

    private static String resolveSecret(String primary, String fallback) {
        return (primary != null && !primary.isBlank()) ? primary : fallback;
    }

    private void assertEnabled() {
        if (!configService.getBoolean("feature.qr_login.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "QR code login is currently disabled");
        }
    }

    private void verifyPollSecret(Map<Object, Object> state, String pollSecret) {
        String storedHash = str(state.get("pollSecretHash"));
        String supplied = pollSecret == null ? "" : pollSecret.trim();
        if (storedHash.isEmpty() || supplied.isEmpty()
                || !constantTimeEquals(storedHash, HashUtils.sha256Hex(supplied))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Invalid QR poll secret");
        }
    }

    private User requireActiveUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null || "DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        if ("PENDING_DELETION".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_PENDING_DELETION);
        }
        if ("MEMORIALIZED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_MEMORIALIZED);
        }
        if ("BANNED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_BANNED);
        }
        return user;
    }

    private Map<String, Object> buildPublicStatus(String qrId, Map<Object, Object> state) {
        String status = str(state.get("status"));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("qrId", qrId);
        res.put("status", status);
        res.put("expiresAt", str(state.get("expiresAt")));
        if ("SCANNED".equals(status) || "CONFIRMED".equals(status)) {
            res.put("maskedNickname", str(state.get("maskedNickname")));
            String av = str(state.get("avatarMediaId"));
            res.put("avatarMediaId", av.isEmpty() ? null : Long.parseLong(av));
        }
        return res;
    }

    private static int clampConfirmCodeLength(int raw) {
        return Math.max(2, Math.min(8, raw));
    }

    private static String normalizeQrId(String qrId) {
        String s = qrId == null ? "" : qrId.trim();
        if (!s.matches("^[A-Za-z0-9_-]{8,128}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid qrId");
        }
        return s;
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String maskNickname(String nick) {
        if (nick == null || nick.isBlank()) return "FuzzStar User";
        String trimmed = nick.trim();
        if (trimmed.length() <= 1) return trimmed + "*";
        return trimmed.charAt(0) + "***";
    }

    private static String maskIp(String ip) {
        if (ip == null || ip.isBlank()) return "unknown";
        String trimmed = ip.trim();
        int lastDot = trimmed.lastIndexOf('.');
        if (lastDot > 0) {
            return trimmed.substring(0, lastDot) + ".*";
        }
        int lastColon = trimmed.lastIndexOf(':');
        if (lastColon > 0) {
            return trimmed.substring(0, lastColon) + ":*";
        }
        return "masked";
    }

    private static String summarizeUserAgent(String ua) {
        if (ua == null || ua.isBlank()) return "Unknown device";
        String s = ua.trim();
        return s.length() > 120 ? s.substring(0, 120) : s;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    public record RefreshCookieSpec(
            String name,
            boolean secure,
            String sameSite,
            Duration maxAge
    ) {}

    public record CreateQrResponse(
            String qrId,
            String qrPayload,
            String pollSecret,
            String confirmCode,
            boolean requireConfirmCode,
            int confirmCodeLength,
            Instant expiresAt,
            int pollIntervalMs
    ) {}
}
