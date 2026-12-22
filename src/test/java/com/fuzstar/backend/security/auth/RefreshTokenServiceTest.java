package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.HashMap;
import java.util.Map;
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

        Map<Object, Object> rotated = new HashMap<>();
        rotated.put("status", "ROTATED");
        rotated.put("familyId", "fam-123");
        rotated.put("userId", "42");
        rotated.put("deviceHash", "dev");

        when(hashOps.entries(anyString())).thenReturn(rotated);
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
}
