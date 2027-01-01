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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QrLoginServiceTest {

    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private HashOperations<String, Object, Object> hashOps;
    private DynamicConfigService configService;
    private UserMapper userMapper;
    private AuthService authService;
    private QrSseHub sseHub;
    private MfaService mfaService;
    private DpopProofService dpopProofService;
    private QrLoginService service;

    private Map<String, Map<Object, Object>> redisHashes;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        hashOps = mock(HashOperations.class);
        configService = mock(DynamicConfigService.class);
        userMapper = mock(UserMapper.class);
        authService = mock(AuthService.class);
        sseHub = mock(QrSseHub.class);
        mfaService = mock(MfaService.class);
        dpopProofService = mock(DpopProofService.class);
        redisHashes = new HashMap<>();

        when(redis.opsForValue()).thenReturn(valueOps);
        when(redis.opsForHash()).thenReturn(hashOps);
        when(valueOps.increment(anyString())).thenReturn(1L);
        when(redis.expire(anyString(), any(Duration.class))).thenReturn(true);

        org.mockito.Mockito.doAnswer(inv -> {
            String key = inv.getArgument(0);
            Map<Object, Object> map = inv.getArgument(1);
            redisHashes.computeIfAbsent(key, k -> new HashMap<>()).putAll(map);
            return null;
        }).when(hashOps).putAll(anyString(), any(Map.class));

        org.mockito.Mockito.doAnswer(inv -> {
            String key = inv.getArgument(0);
            Object hk = inv.getArgument(1);
            Object hv = inv.getArgument(2);
            redisHashes.computeIfAbsent(key, k -> new HashMap<>()).put(hk, hv);
            return null;
        }).when(hashOps).put(anyString(), any(), any());

        when(hashOps.entries(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            Map<Object, Object> data = redisHashes.get(key);
            return data == null ? Map.of() : new HashMap<>(data);
        });

        when(redis.execute(any(RedisScript.class), any(List.class), any())).thenAnswer(inv -> {
            List<String> keys = inv.getArgument(1);
            Object rawArg = inv.getArgument(2);
            String suppliedHash = String.valueOf(rawArg);
            String key = keys.getFirst();
            Map<Object, Object> state = redisHashes.get(key);
            if (state != null
                    && "CONFIRMED".equals(String.valueOf(state.get("status")))
                    && suppliedHash.equals(String.valueOf(state.get("pollSecretHash")))) {
                String uid = String.valueOf(state.get("userId"));
                redisHashes.remove(key);
                return uid;
            }
            return null;
        });

        when(configService.getBoolean("feature.qr_login.enabled")).thenReturn(true);
        when(configService.getInt("auth.qr.ttl_seconds")).thenReturn(120);
        when(configService.getInt("auth.qr.scanned_ttl_seconds")).thenReturn(60);
        when(configService.getInt("auth.qr.poll_interval_ms")).thenReturn(2000);
        when(configService.getInt("auth.qr.max_active_per_ip")).thenReturn(10);
        when(configService.getBoolean("auth.qr.require_confirm_code")).thenReturn(true);
        when(configService.getInt("auth.qr.confirm_code_length")).thenReturn(4);
        when(configService.getBoolean("auth.qr.require_step_up")).thenReturn(false);
        when(configService.getString("auth.qr.deep_link_prefix")).thenReturn("fuzzstar://qr-login");

        service = new QrLoginService(redis, configService, userMapper, authService, sseHub, mock(AuditLogService.class));
        service.setMfaService(mfaService);
        service.setDpopProofService(dpopProofService);
    }

    private User activeUser(long id, String nickname) {
        User u = new User();
        u.setId(id);
        u.setNickname(nickname);
        u.setStatus("ACTIVE");
        u.setAvatarMediaId(100L);
        return u;
    }

    @Test
    void createShouldReturnConfiguredConfirmCodeAndStoreOnlyPollSecretHash() {
        var created = service.create("Mozilla/5.0", "127.0.0.1");

        assertThat(created.qrId()).isNotBlank();
        assertThat(created.qrPayload()).isEqualTo("fuzzstar://qr-login?qrId=" + created.qrId());
        assertThat(created.pollSecret()).isNotBlank();
        assertThat(created.requireConfirmCode()).isTrue();
        assertThat(created.confirmCodeLength()).isEqualTo(4);
        assertThat(created.confirmCode()).matches("^\\d{4}$");
        assertThat(created.pollIntervalMs()).isEqualTo(2000);

        Map<Object, Object> stored = redisHashes.get(QrLoginService.KEY_PREFIX + created.qrId());
        assertThat(stored.get("status")).isEqualTo("PENDING");
        assertThat(stored.get("pollSecretHash")).isEqualTo(HashUtils.sha256Hex(created.pollSecret()));
        assertThat(stored).doesNotContainKey("pollSecret");
    }

    @Test
    void getStatusShouldRejectInvalidSecretMaskNicknameAndReportExpired() {
        var created = service.create("PC", "10.0.0.5");

        assertThatThrownBy(() -> service.getStatus(created.qrId(), "wrong-secret"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);

        when(userMapper.selectById(42L)).thenReturn(activeUser(42L, "FurryFox"));
        service.scan(created.qrId(), 42L);

        var status = service.getStatus(created.qrId(), created.pollSecret());
        assertThat(status.get("status")).isEqualTo("SCANNED");
        assertThat(status.get("maskedNickname")).isEqualTo("F***");

        var expired = service.getStatus("nonexistent1234", "any");
        assertThat(expired.get("status")).isEqualTo("EXPIRED");
    }

    @Test
    void scanShouldTransitionPendingToScannedAndRejectDoubleScan() {
        var created = service.create("PC", "10.0.0.5");
        when(userMapper.selectById(42L)).thenReturn(activeUser(42L, "Wolf"));

        var scanned = service.scan(created.qrId(), 42L);
        assertThat(scanned.get("status")).isEqualTo("SCANNED");
        verify(sseHub).push(eq(created.qrId()), any());

        assertThatThrownBy(() -> service.scan(created.qrId(), 99L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void confirmShouldEnforceConfirmCodeStepUpOwnerAndStatus() {
        var created = service.create("PC", "10.0.0.5");
        when(userMapper.selectById(42L)).thenReturn(activeUser(42L, "Wolf"));
        User banned = activeUser(99L, "Bad");
        banned.setStatus("BANNED");
        when(userMapper.selectById(99L)).thenReturn(banned);

        service.scan(created.qrId(), 42L);

        assertThatThrownBy(() -> service.confirm(created.qrId(), 77L, created.confirmCode(), null, null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);

        assertThatThrownBy(() -> service.confirm(created.qrId(), 42L, "0000".equals(created.confirmCode()) ? "9999" : "0000", null, null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        when(configService.getBoolean("auth.qr.require_step_up")).thenReturn(true);
        doThrow(new BusinessException(ErrorCode.UNAUTHORIZED, "step up failed"))
                .when(mfaService).requireStepUp(42L, "bad-pass", null);
        assertThatThrownBy(() -> service.confirm(created.qrId(), 42L, created.confirmCode(), "bad-pass", null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);

        // User status check on BANNED
        var created2 = service.create("PC", "10.0.0.5");
        assertThatThrownBy(() -> service.scan(created2.qrId(), 99L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.ACCOUNT_BANNED);
    }

    @Test
    void cancelShouldTransitionScannedToCancelled() {
        var created = service.create("PC", "10.0.0.5");
        when(userMapper.selectById(42L)).thenReturn(activeUser(42L, "Wolf"));
        service.scan(created.qrId(), 42L);

        service.cancel(created.qrId(), 42L);
        assertThat(service.getStatus(created.qrId(), created.pollSecret()).get("status")).isEqualTo("CANCELLED");
    }

    @SuppressWarnings("unchecked")
    @Test
    void exchangeShouldAtomicallyConsumeRejectReplayAndDelegateDpop() {
        var created = service.create("PC", "10.0.0.5");
        User user = activeUser(42L, "Wolf");
        when(userMapper.selectById(42L)).thenReturn(user);
        service.scan(created.qrId(), 42L);

        // Unconfirmed exchange rejected
        assertThatThrownBy(() -> service.exchange(created.qrId(), created.pollSecret(), "PC"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.TOKEN_INVALID);

        service.confirm(created.qrId(), 42L, created.confirmCode(), null, null);

        var expectedPair = new AuthService.TokenPairResponse(
                "access-tok", Instant.now().plusSeconds(900),
                "refresh-tok", Instant.now().plusSeconds(3600),
                "fam-1", 42L, "wolf", "USER", "ACTIVE");
        when(dpopProofService.resolveMode()).thenReturn("OPTIONAL");
        when(dpopProofService.verifyProofAndExtractJkt("proof-jwt", "POST", "/api/v1/auth/qr/" + created.qrId() + "/exchange", null))
                .thenReturn("jkt-123");
        when(authService.withDpop(eq("jkt-123"), any(Supplier.class))).thenAnswer(inv -> {
            Supplier<AuthService.TokenPairResponse> supplier = inv.getArgument(1);
            return supplier.get();
        });
        when(authService.issueLoginPairForUser(user, "PC", "LOGIN_QR")).thenReturn(expectedPair);

        var result = service.exchangeRequest(
                created.qrId(), created.pollSecret(), null, "PC",
                "proof-jwt", "POST", "/api/v1/auth/qr/" + created.qrId() + "/exchange");
        assertThat(result.accessToken()).isEqualTo("access-tok");
        verify(authService).withDpop(eq("jkt-123"), any(Supplier.class));

        // Replay rejected because Redis key was deleted atomically
        assertThatThrownBy(() -> service.exchange(created.qrId(), created.pollSecret(), "PC"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.TOKEN_INVALID);
    }
}
