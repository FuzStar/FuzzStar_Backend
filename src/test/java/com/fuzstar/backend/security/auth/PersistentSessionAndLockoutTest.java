package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.auth.mapper.UserRefreshTokenMapper;
import com.fuzstar.backend.security.auth.mapper.UserSessionFamilyMapper;
import com.fuzstar.backend.security.auth.model.UserRefreshToken;
import com.fuzstar.backend.security.auth.model.UserSessionFamily;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PersistentSessionAndLockoutTest {

    @SuppressWarnings("unchecked")
    @Test
    void rotateShouldFallbackToPostgresWhenRedisIsEmptyAfterRestart() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        SetOperations<String, String> setOps = mock(SetOperations.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        UserSessionFamilyMapper famMapper = mock(UserSessionFamilyMapper.class);
        UserRefreshTokenMapper tokMapper = mock(UserRefreshTokenMapper.class);

        when(redis.opsForHash()).thenReturn(hashOps);
        when(redis.opsForSet()).thenReturn(setOps);
        when(cfg.getLong("auth.jwt.refresh_ttl_seconds")).thenReturn(3600L);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(List.of("MISSING", "", "", ""));

        UserRefreshToken dbTok = new UserRefreshToken();
        dbTok.setTokenHash("any");
        dbTok.setFamilyId("fam-pg-1");
        dbTok.setUserId(88L);
        dbTok.setStatus("ACTIVE");
        dbTok.setExpiresAt(OffsetDateTime.now().plusHours(1));
        when(tokMapper.selectById(anyString())).thenReturn(dbTok);
        when(tokMapper.markRotatedIfActive(anyString())).thenReturn(1);

        UserSessionFamily dbFam = new UserSessionFamily();
        dbFam.setFamilyId("fam-pg-1");
        dbFam.setUserId(88L);
        dbFam.setDeviceLabel("Desktop/1.0");
        dbFam.setRevoked(false);
        dbFam.setCreatedAt(OffsetDateTime.now().minusHours(2));
        dbFam.setExpiresAt(OffsetDateTime.now().plusHours(1));
        when(famMapper.selectById("fam-pg-1")).thenReturn(dbFam);

        RefreshTokenService service = new RefreshTokenService(redis, cfg);
        ReflectionTestUtils.setField(service, "familyMapper", famMapper);
        ReflectionTestUtils.setField(service, "tokenMapper", tokMapper);

        RefreshTokenService.RotationResult res = service.rotate("surviving-token", "dev-1");
        assertThat(res.userId()).isEqualTo(88L);
        assertThat(res.refreshToken().familyId()).isEqualTo("fam-pg-1");
        verify(tokMapper).markRotatedIfActive(anyString());
        verify(tokMapper).insert(any(UserRefreshToken.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    void accountLockoutShouldLockAfterMaxFailures() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(cfg.getBoolean("auth.lockout.enabled")).thenReturn(true);
        when(cfg.getInt("auth.lockout.max_failures")).thenReturn(3);
        when(cfg.getInt("auth.lockout.window_seconds")).thenReturn(900);
        when(cfg.getInt("auth.lockout.base_lock_seconds")).thenReturn(300);

        AccountLockoutService lockout = new AccountLockoutService(redis, cfg, null);
        when(valueOps.increment(anyString())).thenReturn(3L);
        lockout.recordFailure("fox@example.com");
        verify(valueOps).set(startsWith("fs:auth:lock:"), eq("1"), any(java.time.Duration.class));

        when(redis.hasKey(startsWith("fs:auth:lock:"))).thenReturn(true);
        assertThatThrownBy(() -> lockout.assertNotLocked("FOX@example.com"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.RATE_LIMITED);
    }
}
