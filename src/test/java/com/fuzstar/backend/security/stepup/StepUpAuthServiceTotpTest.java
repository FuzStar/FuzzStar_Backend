package com.fuzstar.backend.security.stepup;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StepUpAuthServiceTotpTest {

    @SuppressWarnings("unchecked")
    @Test
    void requireTotpStepUpShouldAcceptOnlyTotpMarker() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);

        StepUpAuthService svc = new StepUpAuthService(
                redis,
                mock(DynamicConfigService.class),
                mock(UserMapper.class),
                mock(PasswordEncoder.class),
                mock(AuditLogService.class),
                mock(com.fuzstar.backend.security.mfa.MfaService.class));

        when(valueOps.get("fs:stepup:1")).thenReturn("PASSWORD:9999999999");
        assertThat(svc.hasValidTotpStepUp(1L)).isFalse();
        assertThatThrownBy(() -> svc.requireTotpStepUp(1L))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.STEP_UP_REQUIRED);

        when(valueOps.get("fs:stepup:1")).thenReturn(null);
        assertThat(svc.hasValidTotpStepUp(1L)).isFalse();

        when(valueOps.get("fs:stepup:1")).thenReturn("TOTP:9999999999");
        assertThat(svc.hasValidTotpStepUp(1L)).isTrue();
        svc.requireTotpStepUp(1L);
    }
}
