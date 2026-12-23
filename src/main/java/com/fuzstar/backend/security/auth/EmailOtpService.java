package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.mail.service.DynamicMailService;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;

@Service
public class EmailOtpService {
    private static final Logger log = LoggerFactory.getLogger(EmailOtpService.class);
    private static final String OTP_PREFIX = "fs:otp:";
    private static final String COOLDOWN_PREFIX = "fs:otp:cd:";
    private static final String ATTEMPT_PREFIX = "fs:otp:att:";
    private static final Set<String> PURPOSES = Set.of(
            "REGISTER", "LOGIN", "DELETE_ACCOUNT", "UNBAN_VERIFY", "PASSWORD_RESET");
    private static final DefaultRedisScript<Long> CONSUME_OTP_SCRIPT = new DefaultRedisScript<>(
            "local v = redis.call('GET', KEYS[1]) "
                    + "if not v then return 0 end "
                    + "if v == ARGV[1] then redis.call('DEL', KEYS[1]); return 1 end "
                    + "return 0", Long.class);

    private final StringRedisTemplate redis;
    private final DynamicConfigService configService;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final BootstrapProperties props;
    private final EmailTemplateService templateService;
    @Autowired(required = false)
    @Lazy
    private DynamicMailService dynamicMailService;

    public EmailOtpService(StringRedisTemplate redis,
                           DynamicConfigService configService,
                           ObjectProvider<JavaMailSender> mailSenderProvider,
                           BootstrapProperties props,
                           EmailTemplateService templateService) {
        this.redis = redis;
        this.configService = configService;
        this.mailSenderProvider = mailSenderProvider;
        this.props = props;
        this.templateService = templateService;
    }

    public void sendOtp(String email, String purpose) {
        String normalized = normalizeEmail(email);
        String normalizedPurpose = validatePurpose(purpose);
        int ttlSeconds = configService.getInt("auth.otp.ttl_seconds");
        int cooldownSeconds = configService.getInt("auth.otp.cooldown_seconds");

        String cdKey = COOLDOWN_PREFIX + normalizedPurpose + ":" + normalized;
        Boolean acquired = redis.opsForValue().setIfAbsent(cdKey, "1", Duration.ofSeconds(cooldownSeconds));
        if (!Boolean.TRUE.equals(acquired)) {
            throw new BusinessException(ErrorCode.OTP_COOLDOWN);
        }
        try {
            String code = HashUtils.randomNumericCode(6);
            String otpKey = OTP_PREFIX + normalizedPurpose + ":" + normalized;
            redis.opsForValue().set(otpKey, HashUtils.sha256Hex(code), Duration.ofSeconds(ttlSeconds));
            redis.delete(ATTEMPT_PREFIX + normalizedPurpose + ":" + normalized);

            JavaMailSender sender = dynamicMailService != null
                    ? dynamicMailService.resolveMailSender()
                    : mailSenderProvider.getIfAvailable();
            if (sender == null) {
                log.info("OTP generated [purpose={}, email={}] (mail sender unavailable)", normalizedPurpose, normalized);
                return;
            }
            EmailTemplateService.RenderedEmail rendered = templateService.renderOtp(normalizedPurpose, code, ttlSeconds);
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            String from = dynamicMailService != null ? dynamicMailService.resolveFromAddress() : props.getMailFrom();
            helper.setFrom(from);
            helper.setTo(normalized);
            helper.setSubject(rendered.subject());
            helper.setText(rendered.plainText(), rendered.html());
            sender.send(message);
        } catch (Exception e) {
            log.warn("Failed to send OTP email to {} (purpose={}): {}", normalized, normalizedPurpose, e.getMessage());
            redis.delete(COOLDOWN_PREFIX + normalizedPurpose + ":" + normalized);
            redis.delete(OTP_PREFIX + normalizedPurpose + ":" + normalized);
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Failed to send verification email, please retry later");
        }
    }

    public void verifyAndConsume(String email, String purpose, String code) {
        String normalized = normalizeEmail(email);
        String normalizedPurpose = validatePurpose(purpose);
        String otpKey = OTP_PREFIX + normalizedPurpose + ":" + normalized;
        String attKey = ATTEMPT_PREFIX + normalizedPurpose + ":" + normalized;

        int maxAttempts = configService.getInt("auth.otp.max_attempts");
        Long attempts = redis.opsForValue().increment(attKey);
        if (attempts != null && attempts == 1L) {
            redis.expire(attKey, Duration.ofSeconds(configService.getInt("auth.otp.ttl_seconds")));
        }
        if (attempts != null && attempts > maxAttempts) {
            redis.delete(otpKey);
            throw new BusinessException(ErrorCode.OTP_INVALID, "Too many failed OTP attempts");
        }

        String supplied = code == null ? "" : code.trim();
        boolean validShape = supplied.length() <= 16;
        Long consumed = validShape
                ? redis.execute(CONSUME_OTP_SCRIPT, List.of(otpKey), HashUtils.sha256Hex(supplied))
                : 0L;
        if (!Long.valueOf(1L).equals(consumed)) {
            throw new BusinessException(ErrorCode.OTP_INVALID);
        }
        redis.delete(attKey);
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank() || email.length() > 160) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid email");
        }
        return email.trim().toLowerCase();
    }

    private String validatePurpose(String purpose) {
        if (purpose == null || !PURPOSES.contains(purpose.trim().toUpperCase())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid OTP purpose");
        }
        return purpose.trim().toUpperCase();
    }
}
