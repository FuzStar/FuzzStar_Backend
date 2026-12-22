package com.fuzstar.backend.identity.service;

import com.fuzstar.backend.identity.mapper.UserNotificationPreferenceMapper;
import com.fuzstar.backend.identity.model.UserNotificationPreference;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

@Service
public class NotificationPreferenceService {

    private final UserNotificationPreferenceMapper mapper;

    public NotificationPreferenceService(UserNotificationPreferenceMapper mapper) {
        this.mapper = mapper;
    }

    public UserNotificationPreference getOrDefault(Long userId) {
        UserNotificationPreference existing = mapper.selectById(userId);
        return existing != null ? existing : UserNotificationPreference.defaults(userId);
    }

    public UserNotificationPreference update(Long userId, UserNotificationPreference req) {
        UserNotificationPreference existing = mapper.selectById(userId);
        UserNotificationPreference target = existing != null ? existing : UserNotificationPreference.defaults(userId);
        if (req.getInAppEnabled() != null) target.setInAppEnabled(req.getInAppEnabled());
        if (req.getEmailEnabled() != null) target.setEmailEnabled(req.getEmailEnabled());
        if (req.getNotifyNewDeviceLogin() != null) target.setNotifyNewDeviceLogin(req.getNotifyNewDeviceLogin());
        if (req.getNotifySecurityAlerts() != null) target.setNotifySecurityAlerts(req.getNotifySecurityAlerts());
        if (req.getNotifySocialInteractions() != null) target.setNotifySocialInteractions(req.getNotifySocialInteractions());
        if (req.getNotifyTagClaims() != null) target.setNotifyTagClaims(req.getNotifyTagClaims());
        if (req.getNotifyCoauthorInvites() != null) target.setNotifyCoauthorInvites(req.getNotifyCoauthorInvites());
        if (req.getNotifyAnnouncements() != null) target.setNotifyAnnouncements(req.getNotifyAnnouncements());
        target.setUserId(userId);
        target.setUpdatedAt(OffsetDateTime.now());
        if (existing == null) {
            mapper.insert(target);
        } else {
            mapper.updateById(target);
        }
        return target;
    }

    public boolean shouldDeliverInApp(Long userId, String notificationType) {
        if ("PENALTY".equals(notificationType) || "MODERATION".equals(notificationType)) {
            return true; // Mandatory governance notices are always delivered
        }
        UserNotificationPreference p = getOrDefault(userId);
        if (!Boolean.TRUE.equals(p.getInAppEnabled())) {
            return false;
        }
        return isCategoryEnabled(p, notificationType);
    }

    public boolean shouldDeliverEmail(Long userId, String alertType) {
        UserNotificationPreference p = getOrDefault(userId);
        if (!Boolean.TRUE.equals(p.getEmailEnabled())) {
            return false;
        }
        return isCategoryEnabled(p, alertType);
    }

    private boolean isCategoryEnabled(UserNotificationPreference p, String type) {
        if (type == null) return true;
        return switch (type) {
            case "NEW_DEVICE_LOGIN" -> Boolean.TRUE.equals(p.getNotifyNewDeviceLogin());
            case "SECURITY_ALERT" -> Boolean.TRUE.equals(p.getNotifySecurityAlerts());
            case "FURSONA_TAG_REQUEST", "FURSONA_TAG_APPROVED",
                 "FURSUIT_TAG_REQUEST", "FURSUIT_TAG_APPROVED" -> Boolean.TRUE.equals(p.getNotifyTagClaims());
            case "COAUTHOR_INVITE" -> Boolean.TRUE.equals(p.getNotifyCoauthorInvites());
            case "ANNOUNCEMENT" -> Boolean.TRUE.equals(p.getNotifyAnnouncements());
            case "LIKE", "COMMENT", "FOLLOW", "BOOKMARK" -> Boolean.TRUE.equals(p.getNotifySocialInteractions());
            default -> true;
        };
    }
}
