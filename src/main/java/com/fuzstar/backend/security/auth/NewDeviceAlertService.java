package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.service.NotificationPreferenceService;
import com.fuzstar.backend.social.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Tracks known device hashes per user in Redis and sends customizable in-app/email alerts
 * when a login occurs from a new device.
 */
@Service
public class NewDeviceAlertService {
    private static final Logger log = LoggerFactory.getLogger(NewDeviceAlertService.class);
    private static final String KNOWN_DEV_PREFIX = "fs:auth:known_dev:";

    private final StringRedisTemplate redis;
    private final DynamicConfigService configService;
    private final NotificationPreferenceService preferenceService;
    private final NotificationService notificationService;
    private final JavaMailSender mailSender;

    @Autowired
    public NewDeviceAlertService(StringRedisTemplate redis,
                                 DynamicConfigService configService,
                                 NotificationPreferenceService preferenceService,
                                 NotificationService notificationService,
                                 @Autowired(required = false) JavaMailSender mailSender) {
        this.redis = redis;
        this.configService = configService;
        this.preferenceService = preferenceService;
        this.notificationService = notificationService;
        this.mailSender = mailSender;
    }

    public boolean checkAndAlert(User user, String deviceHash, String userAgent) {
        if (user == null || user.getId() == null || deviceHash == null || deviceHash.isBlank()) {
            return false;
        }
        String key = KNOWN_DEV_PREFIX + user.getId();
        Boolean existed = redis.opsForSet().isMember(key, deviceHash);
        redis.opsForSet().add(key, deviceHash);
        redis.expire(key, Duration.ofDays(90));
        if (Boolean.TRUE.equals(existed)) {
            return false;
        }
        if (!configService.getBoolean("auth.new_device_alert.enabled")) {
            return false;
        }
        String deviceLabel = (userAgent == null || userAgent.isBlank())
                ? "Unknown device"
                : userAgent.substring(0, Math.min(100, userAgent.length()));

        if (preferenceService.shouldDeliverInApp(user.getId(), "NEW_DEVICE_LOGIN")) {
            try {
                notificationService.notifyUser(user.getId(), null, "NEW_DEVICE_LOGIN", "USER", user.getId(),
                        Map.of("device", deviceLabel, "at", Instant.now().toString()));
            } catch (Exception e) {
                log.warn("Failed to send in-app new-device alert userId={}: {}", user.getId(), e.getMessage());
            }
        }
        if (mailSender != null && user.getEmail() != null && !user.getEmail().isBlank()
                && preferenceService.shouldDeliverEmail(user.getId(), "NEW_DEVICE_LOGIN")) {
            try {
                SimpleMailMessage msg = new SimpleMailMessage();
                msg.setTo(user.getEmail());
                msg.setSubject("FuzzStar 新设备登录提醒");
                msg.setText("检测到您的账号在新设备上登录：\n设备：" + deviceLabel
                        + "\n时间：" + Instant.now()
                        + "\n如非本人操作，请立即修改密码或在会话管理中下线该设备。");
                mailSender.send(msg);
            } catch (Exception e) {
                log.warn("Failed to send email new-device alert userId={}: {}", user.getId(), e.getMessage());
            }
        }
        return true;
    }
}
