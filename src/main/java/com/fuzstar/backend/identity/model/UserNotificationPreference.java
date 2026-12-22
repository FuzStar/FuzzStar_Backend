package com.fuzstar.backend.identity.model;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("user_notification_preferences")
public class UserNotificationPreference {
    @TableId
    private Long userId;
    private Boolean inAppEnabled;
    private Boolean emailEnabled;
    private Boolean notifyNewDeviceLogin;
    private Boolean notifySecurityAlerts;
    private Boolean notifySocialInteractions;
    private Boolean notifyTagClaims;
    private Boolean notifyCoauthorInvites;
    private Boolean notifyAnnouncements;
    private OffsetDateTime updatedAt;

    public static UserNotificationPreference defaults(Long userId) {
        UserNotificationPreference p = new UserNotificationPreference();
        p.setUserId(userId);
        p.setInAppEnabled(true);
        p.setEmailEnabled(true);
        p.setNotifyNewDeviceLogin(true);
        p.setNotifySecurityAlerts(true);
        p.setNotifySocialInteractions(true);
        p.setNotifyTagClaims(true);
        p.setNotifyCoauthorInvites(true);
        p.setNotifyAnnouncements(true);
        return p;
    }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Boolean getInAppEnabled() { return inAppEnabled; }
    public void setInAppEnabled(Boolean inAppEnabled) { this.inAppEnabled = inAppEnabled; }
    public Boolean getEmailEnabled() { return emailEnabled; }
    public void setEmailEnabled(Boolean emailEnabled) { this.emailEnabled = emailEnabled; }
    public Boolean getNotifyNewDeviceLogin() { return notifyNewDeviceLogin; }
    public void setNotifyNewDeviceLogin(Boolean notifyNewDeviceLogin) { this.notifyNewDeviceLogin = notifyNewDeviceLogin; }
    public Boolean getNotifySecurityAlerts() { return notifySecurityAlerts; }
    public void setNotifySecurityAlerts(Boolean notifySecurityAlerts) { this.notifySecurityAlerts = notifySecurityAlerts; }
    public Boolean getNotifySocialInteractions() { return notifySocialInteractions; }
    public void setNotifySocialInteractions(Boolean notifySocialInteractions) { this.notifySocialInteractions = notifySocialInteractions; }
    public Boolean getNotifyTagClaims() { return notifyTagClaims; }
    public void setNotifyTagClaims(Boolean notifyTagClaims) { this.notifyTagClaims = notifyTagClaims; }
    public Boolean getNotifyCoauthorInvites() { return notifyCoauthorInvites; }
    public void setNotifyCoauthorInvites(Boolean notifyCoauthorInvites) { this.notifyCoauthorInvites = notifyCoauthorInvites; }
    public Boolean getNotifyAnnouncements() { return notifyAnnouncements; }
    public void setNotifyAnnouncements(Boolean notifyAnnouncements) { this.notifyAnnouncements = notifyAnnouncements; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
