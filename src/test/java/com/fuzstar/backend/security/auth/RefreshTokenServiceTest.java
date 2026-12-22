package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RefreshTokenServiceTest {

    @SuppressWarnings("unchecked")
    @Test
    void shouldRevokeEntireFamilyWhenRotatedTokenReused() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        SetOperations<String, String> setOps = mock(SetOperations.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);

        when(redis.opsForHash()).thenReturn(hashOps);
        when(redis.opsForSet()).thenReturn(setOps);
        when(cfg.getLong("auth.jwt.refresh_ttl_seconds")).thenReturn(3600L);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(List.of("REPLAY", "42", "fam-123", "dev"));
        when(setOps.members("fs:rt:fam:fam-123")).thenReturn(Set.of("h1", "h2"));

        RefreshTokenService service = new RefreshTokenService(redis, cfg);
        assertThatThrownBy(() -> service.rotate("old-token", "dev"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_REUSE_DETECTED);

        verify(redis).delete("fs:rt:tok:h1");
        verify(redis).delete("fs:rt:tok:h2");
        verify(redis).delete("fs:rt:fam:fam-123");
        verify(setOps).remove("fs:rt:ufams:42", "fam-123");
    }

    @SuppressWarnings("unchecked")
    @Test
    void shouldIssueNewTokenWhenAtomicScriptReturnsOk() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        SetOperations<String, String> setOps = mock(SetOperations.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(redis.opsForHash()).thenReturn(hashOps);
        when(redis.opsForSet()).thenReturn(setOps);
        when(cfg.getLong("auth.jwt.refresh_ttl_seconds")).thenReturn(3600L);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(List.of("OK", "42", "fam-1", "dev"));

        RefreshTokenService service = new RefreshTokenService(redis, cfg);
        RefreshTokenService.RotationResult result = service.rotate("valid-token", "dev");
        assertThat(result.userId()).isEqualTo(42L);
        assertThat(result.refreshToken().familyId()).isEqualTo("fam-1");
        assertThat(result.refreshToken().token()).isNotBlank();
        verify(hashOps).putAll(startsWith("fs:rt:tok:"), any());
        verify(setOps).add(eq("fs:rt:fam:fam-1"), anyString());
    }

    @Test
    void shouldRejectMissingTokenWithoutTouchingFamily() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getLong("auth.jwt.refresh_ttl_seconds")).thenReturn(3600L);
        when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(List.of("MISSING", "", "", ""));
        RefreshTokenService service = new RefreshTokenService(redis, cfg);
        assertThatThrownBy(() -> service.rotate("nope", "dev"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);
        verify(redis, never()).delete(anyString());
    }

    @Test
    void shouldRejectNullAndBlankTokens() {
        RefreshTokenService service = new RefreshTokenService(mock(StringRedisTemplate.class), mock(DynamicConfigService.class));
        assertThatThrownBy(() -> service.rotate(null, "dev")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.rotate("  ", "dev")).isInstanceOf(BusinessException.class);
    }
}
