package com.fuzstar.backend.identity.sms;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PhoneVerificationControllerTest {
    private DynamicConfigService config;
    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private SmsVerificationGateway gateway;
    private UserMapper userMapper;
    private PhoneVerificationController controller;
    private AuthPrincipal principal;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        config = mock(DynamicConfigService.class);
        redis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        gateway = mock(SmsVerificationGateway.class);
        userMapper = mock(UserMapper.class);
        when(gateway.providerName()).thenReturn("TEST");
        when(redis.opsForValue()).thenReturn(valueOps);
        when(config.getString("identity.sms.provider")).thenReturn("TEST");
        when(config.getInt("auth.otp.cooldown_seconds")).thenReturn(60);
        when(config.getInt("auth.otp.ttl_seconds")).thenReturn(300);
        when(config.getInt("auth.otp.max_attempts")).thenReturn(3);
        PhoneVerificationService service = new PhoneVerificationService(config, List.of(gateway), redis, userMapper);
        controller = new PhoneVerificationController(service);
        principal = new AuthPrincipal(5L, "fox", "USER", 1, "jti");
    }

    @Test
    void sendOtpEnforcesAtomicCooldown() {
        when(valueOps.setIfAbsent(anyString(), eq("1"), any(Duration.class))).thenReturn(true, false);
        controller.sendOtp(new PhoneVerificationController.SendPhoneOtpRequest("+8613800138000"), principal);
        verify(gateway).sendCode(eq("+8613800138000"), anyString());
        assertThatThrownBy(() -> controller.sendOtp(
                new PhoneVerificationController.SendPhoneOtpRequest("+8613800138000"), principal))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_COOLDOWN);
        verify(gateway, times(1)).sendCode(anyString(), anyString());
    }

    @SuppressWarnings("unchecked")
    @Test
    void bindRejectsAfterMaxAttemptsAndBindsOnCorrectCode() {
        String phone = "+8613800138000";
        String key = "fs:sms:otp:5:" + HashUtils.sha256Hex(phone);
        when(valueOps.increment(anyString())).thenReturn(1L);
        when(redis.execute(any(DefaultRedisScript.class), anyList(), anyString())).thenReturn(1L);
        User user = new User(); user.setId(5L);
        when(userMapper.selectById(5L)).thenReturn(user);

        controller.bind(new PhoneVerificationController.BindPhoneRequest(phone, "123456"), principal);
        assertThat(user.getPhoneHash()).isEqualTo(HashUtils.sha256Hex(phone));
        verify(userMapper).updateById(user);

        when(valueOps.increment(anyString())).thenReturn(4L);
        assertThatThrownBy(() -> controller.bind(
                new PhoneVerificationController.BindPhoneRequest(phone, "123456"), principal))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_INVALID);
    }
}
