package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.config.SecurityProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mail.javamail.JavaMailSender;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class EmailOtpServiceTest {

    @SuppressWarnings("unchecked")
    private Setup setup(boolean cooldownAcquired, boolean sendFails) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(cooldownAcquired);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getInt("auth.otp.ttl_seconds")).thenReturn(300);
        when(cfg.getInt("auth.otp.cooldown_seconds")).thenReturn(60);
        when(cfg.getInt("auth.otp.max_attempts")).thenReturn(5);
        JavaMailSender sender = mock(JavaMailSender.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(message);
        if (sendFails) {
            doThrow(new RuntimeException("smtp down")).when(sender).send(any(MimeMessage.class));
        }
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        BootstrapProperties bootstrap = new BootstrapProperties();
        bootstrap.setMailFrom("noreply@fuzzstar.org");
        SecurityProperties sec = new SecurityProperties();
        sec.setPublicUrl("https://fuzzstar.org");
        EmailTemplateService templates = new EmailTemplateService(sec);
        EmailOtpService svc = new EmailOtpService(redis, cfg, provider, bootstrap, templates);
        return new Setup(svc, redis, sender);
    }

    private record Setup(EmailOtpService svc, StringRedisTemplate redis, JavaMailSender sender) {}

    @Test
    void shouldRenderAndSendBrandedHtmlEmail() throws Exception {
        Setup s = setup(true, false);
        s.svc().sendOtp("  Fox@Example.COM ", "LOGIN");
        verify(s.redis()).delete("fs:otp:att:LOGIN:fox@example.com");
        verify(s.redis().opsForValue()).set(eq("fs:otp:LOGIN:fox@example.com"), anyString(), any(Duration.class));
        ArgumentCaptor<MimeMessage> cap = ArgumentCaptor.forClass(MimeMessage.class);
        verify(s.sender()).send(cap.capture());
        MimeMessage msg = cap.getValue();
        assertThat(msg.getSubject()).isEqualTo("星绒社区 · 登录星绒社区");
        assertThat(msg.getAllRecipients()[0].toString()).isEqualTo("fox@example.com");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        msg.writeTo(out);
        String raw = out.toString(StandardCharsets.UTF_8);
        assertThat(raw).contains("#f5f2ea", "#d97757", "text/html");
    }

    @Test
    void shouldRespectAtomicCooldown() {
        Setup s = setup(false, false);
        assertThatThrownBy(() -> s.svc().sendOtp("fox@example.com", "REGISTER"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.OTP_COOLDOWN);
        verifyNoInteractions(s.sender());
    }

    @Test
    void shouldCleanupCooldownAndOtpWhenSmtpFails() {
        Setup s = setup(true, true);
        assertThatThrownBy(() -> s.svc().sendOtp("fox@example.com", "REGISTER"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INTERNAL_ERROR);
        verify(s.redis()).delete("fs:otp:cd:REGISTER:fox@example.com");
        verify(s.redis()).delete("fs:otp:REGISTER:fox@example.com");
    }
}
