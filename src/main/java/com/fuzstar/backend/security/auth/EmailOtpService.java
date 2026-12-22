package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
public class EmailOtpService {
    private static final Logger log = LoggerFactory.getLogger(EmailOtpService.class);
    private static final String OTP_PREFIX = "fs:otp:";
    private static final String COOLDOWN_PREFIX = "fs:otp:cd:";
    private static final String ATTEMPT_PREFIX = "fs:otp:att:";

    private final StringRedisTemplate redis;
    private final DynamicConfigService configService;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final BootstrapProperties props;

    public EmailOtpService(StringRedisTemplate redis,
                           DynamicConfigService configService,
                           ObjectProvider<JavaMailSender> mailSenderProvider,
                           BootstrapProperties props) {
        this.redis = redis;
        this.configService = configService;
        this.mailSenderProvider = mailSenderProvider;
        this.props = props;
    }

    public void sendOtp(String email, String purpose) {
        String normalized = email.trim().toLowerCase();
        String cdKey = COOLDOWN_PREFIX + purpose + ":" + normalized;
        if (Boolean.TRUE.equals(redis.hasKey(cdKey))) {
            throw new BusinessException(ErrorCode.OTP_COOLDOWN);
        }
        int ttlSeconds = configService.getInt("auth.otp.ttl_seconds");
        int cooldownSeconds = configService.getInt("auth.otp.cooldown_seconds");

        String code = HashUtils.randomNumericCode(6);
        String otpKey = OTP_PREFIX + purpose + ":" + normalized;
        redis.opsForValue().set(otpKey, HashUtils.sha256Hex(code), Duration.ofSeconds(ttlSeconds));
        redis.opsForValue().set(cdKey, "1", Duration.ofSeconds(cooldownSeconds));
        redis.delete(ATTEMPT_PREFIX + purpose + ":" + normalized);

        JavaMailSender sender = mailSenderProvider.getIfAvailable();
        if (sender != null) {
            try {
                SimpleMailMessage msg = new SimpleMailMessage();
                msg.setFrom(props.getMailFrom());
                msg.setTo(normalized);
                msg.setSubject("FuzzStar Verification Code (" + purpose + ")");
                msg.setText("Your verification code is: " + code + " (valid for " + ttlSeconds + " seconds).");
                sender.send(msg);
            } catch (Exception e) {
                log.warn("Failed to send OTP email to {} (purpose={}): {}", normalized, purpose, e.getMessage());
            }
        } else {
            log.info("OTP generated [purpose={}, email={}, code={}] (mail sender unavailable)", purpose, normalized, code);
        }
    }

    public void verifyAndConsume(String email, String purpose, String code) {
        String normalized = email.trim().toLowerCase();
        String otpKey = OTP_PREFIX + purpose + ":" + normalized;
        String attKey = ATTEMPT_PREFIX + purpose + ":" + normalized;

        int maxAttempts = configService.getInt("auth.otp.max_attempts");
        Long attempts = redis.opsForValue().increment(attKey);
        if (attempts != null && attempts == 1L) {
            redis.expire(attKey, Duration.ofSeconds(configService.getInt("auth.otp.ttl_seconds")));
        }
        if (attempts != null && attempts > maxAttempts) {
            redis.delete(otpKey);
            throw new BusinessException(ErrorCode.OTP_INVALID, "Too many failed OTP attempts");
        }

        String expectedHash = redis.opsForValue().get(otpKey);
        if (expectedHash == null || !expectedHash.equals(HashUtils.sha256Hex(code))) {
            throw new BusinessException(ErrorCode.OTP_INVALID);
        }
        redis.delete(otpKey);
        redis.delete(attKey);
    }
}
