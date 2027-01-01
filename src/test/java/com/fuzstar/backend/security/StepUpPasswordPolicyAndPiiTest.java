package com.fuzstar.backend.security;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.common.web.ReadOnlyModeInterceptor;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.PasswordPolicyService;
import com.fuzstar.backend.security.auth.mapper.UserPasswordHistoryMapper;
import com.fuzstar.backend.security.auth.model.UserPasswordHistory;
import com.fuzstar.backend.security.stepup.StepUpAuthService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class StepUpPasswordPolicyAndPiiTest {

    @Test
    void piiProtectionShouldEncryptRotateAndRedact() {
        PiiProtectionService oldSvc = new PiiProtectionService("old-secret-key-0123456789abcdef", null);
        PiiProtectionService newSvc = new PiiProtectionService("new-secret-key-0123456789abcdef", "old-secret-key-0123456789abcdef");

        String ct = oldSvc.encrypt("13800138000");
        assertThat(ct).startsWith("pii:v1:").doesNotContain("13800138000");
        assertThat(newSvc.decrypt(ct)).isEqualTo("13800138000");
        assertThat(newSvc.blindIndex("Fox@Example.com")).isEqualTo(newSvc.blindIndex("fox@example.com"));

        assertThat(PiiProtectionService.maskEmail("foxartist@example.com")).isEqualTo("f***t@example.com");
        assertThat(PiiProtectionService.maskPhone("13800138000")).isEqualTo("138****8000");
        assertThat(PiiProtectionService.maskIp("10.20.30.40")).isEqualTo("10.20.30.*");
    }

    @Test
    void passwordPolicyShouldRejectWeakUsernameAndReusedPasswords() {
        UserPasswordHistoryMapper historyMapper = mock(UserPasswordHistoryMapper.class);
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("security.password.reject_weak_list")).thenReturn(true);
        when(cfg.getInt("security.password.history_count")).thenReturn(3);

        PasswordPolicyService svc = new PasswordPolicyService(historyMapper, encoder, cfg);

        assertThatThrownBy(() -> svc.validateNewPassword(1L, "foxuser", "fox@example.com", "password123"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> svc.validateNewPassword(1L, "foxuser", "a@example.com", "MyFoxUser!99"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        UserPasswordHistory h = new UserPasswordHistory();
        h.setPasswordHash(encoder.encode("OldStrong#2025"));
        when(historyMapper.selectList(any())).thenReturn(List.of(h));

        assertThatThrownBy(() -> svc.validateNewPassword(1L, "other", "a@b.com", "OldStrong#2025"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        svc.validateNewPassword(1L, "other", "a@b.com", "NewBrand#2026");
    }

    @Test
    @SuppressWarnings("unchecked")
    void stepUpAndReadOnlyModeShouldEnforceGuards() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        UserMapper userMapper = mock(UserMapper.class);
        AuditLogService audit = mock(AuditLogService.class);
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

        when(cfg.getBoolean("security.step_up.enabled")).thenReturn(true);
        when(cfg.getLong("security.step_up.ttl_seconds")).thenReturn(600L);

        User user = new User();
        user.setId(7L);
        user.setPasswordHash(encoder.encode("StrongPass!42"));
        when(userMapper.selectById(7L)).thenReturn(user);

        StepUpAuthService stepUp = new StepUpAuthService(redis, cfg, userMapper, encoder, audit,
                mock(com.fuzstar.backend.security.mfa.MfaService.class));
        assertThatThrownBy(() -> stepUp.requireStepUp(7L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.STEP_UP_REQUIRED);

        Map<String, Object> granted = stepUp.verifyAndGrant(7L, "StrongPass!42", null);
        assertThat(granted.get("granted")).isEqualTo(true);
        when(ops.get("fs:stepup:7")).thenReturn("PASSWORD:9999999999");
        stepUp.requireStepUp(7L);

        // Read-only kill-switch
        when(cfg.getBoolean("security.readonly_mode.enabled")).thenReturn(true);
        when(cfg.getString("security.readonly_mode.message")).thenReturn("Maintenance");
        ReadOnlyModeInterceptor interceptor = new ReadOnlyModeInterceptor(cfg);

        MockHttpServletRequest writeReq = new MockHttpServletRequest("POST", "/api/v1/artworks");
        assertThatThrownBy(() -> interceptor.preHandle(writeReq, new MockHttpServletResponse(), new Object()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.READ_ONLY_MODE);

        MockHttpServletRequest readReq = new MockHttpServletRequest("GET", "/api/v1/artworks");
        assertThat(interceptor.preHandle(readReq, new MockHttpServletResponse(), new Object())).isTrue();

        MockHttpServletRequest loginReq = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        assertThat(interceptor.preHandle(loginReq, new MockHttpServletResponse(), new Object())).isTrue();
    }
}
