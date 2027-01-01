package com.fuzstar.backend.security.captcha;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.tencent.Tc3Signer;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class Tc3SignerAndCaptchaTest {

    @Test
    void tc3SignerShouldProduceStandardAuthorizationHeader() {
        Map<String, String> headers = Tc3Signer.sign(
                "AKIDtest", "KEYtest", "faceid", "faceid.tencentcloudapi.com",
                "DetectAuth", "2018-03-01", "ap-guangzhou", "{\"RuleId\":\"1\"}",
                Instant.ofEpochSecond(1700000000L)
        );
        assertThat(headers.get("Authorization"))
                .startsWith("TC3-HMAC-SHA256 Credential=AKIDtest/")
                .contains("/faceid/tc3_request")
                .contains("Signature=");
        assertThat(headers.get("X-TC-Action")).isEqualTo("DetectAuth");
    }

    @Test
    @SuppressWarnings("unchecked")
    void captchaServiceShouldHandleMockDisabledUnconfiguredAndReplayProtection() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true, false);
        when(cfg.getInt("captcha.replay_ttl_seconds", 300)).thenReturn(300);

        CaptchaService service = new CaptchaService(cfg, redis, JsonMapper.builder().build());

        when(cfg.getString("captcha.provider", "TENCENT_CAPTCHA")).thenReturn("DISABLED");
        assertThat(service.verify(null, "127.0.0.1").passed()).isTrue();

        // MOCK enforces single-use replay protection
        when(cfg.getString("captcha.provider", "TENCENT_CAPTCHA")).thenReturn("MOCK");
        assertThat(service.verify(new CaptchaService.CaptchaPayload("ok", null, null, null, null, null, null), "127.0.0.1").passed()).isTrue();
        CaptchaService.CaptchaResult replay = service.verify(
                new CaptchaService.CaptchaPayload("ok", null, null, null, null, null, null), "127.0.0.1");
        assertThat(replay.passed()).isFalse();
        assertThat(replay.reason()).isEqualTo("replay_detected");
        assertThat(service.verify(new CaptchaService.CaptchaPayload("fail", null, null, null, null, null, null), "127.0.0.1").passed()).isFalse();

        // Unconfigured provider respects FAIL_OPEN even when client sends no token
        when(cfg.getString("captcha.provider", "TENCENT_CAPTCHA")).thenReturn("CLOUDFLARE_TURNSTILE");
        when(cfg.getString("captcha.turnstile.secret_key", "")).thenReturn("");
        when(cfg.getString("captcha.fail_mode", "FAIL_OPEN")).thenReturn("FAIL_OPEN");
        CaptchaService.CaptchaResult openRes = service.verify(null, "127.0.0.1");
        assertThat(openRes.passed()).isTrue();
        assertThat(openRes.reason()).isEqualTo("not_configured_fail_open");

        when(cfg.getString("captcha.fail_mode", "FAIL_OPEN")).thenReturn("FAIL_CLOSED");
        CaptchaService.CaptchaResult closedRes = service.verify(null, "127.0.0.1");
        assertThat(closedRes.passed()).isFalse();
        assertThat(closedRes.reason()).isEqualTo("not_configured_fail_closed");
    }
}
