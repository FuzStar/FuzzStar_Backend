package com.fuzstar.backend.social.preference.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("notification_preferences")
public class NotificationPreference {
    @TableId(value = "user_id", type = IdType.INPUT)
    private Long userId;
    private Boolean interactionEnabled;
    private Boolean moderationEnabled;
    private Boolean dmEnabled;
    private Boolean systemEnabled;
    private Boolean campaignEnabled;
    private Boolean dndEnabled;
    private Integer dndStartHour;
    private Integer dndEndHour;
    private String digestMode;
    private OffsetDateTime updatedAt;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Boolean getInteractionEnabled() { return interactionEnabled; }
    public void setInteractionEnabled(Boolean interactionEnabled) { this.interactionEnabled = interactionEnabled; }
    public Boolean getModerationEnabled() { return moderationEnabled; }
    public void setModerationEnabled(Boolean moderationEnabled) { this.moderationEnabled = moderationEnabled; }
    public Boolean getDmEnabled() { return dmEnabled; }
    public void setDmEnabled(Boolean dmEnabled) { this.dmEnabled = dmEnabled; }
    public Boolean getSystemEnabled() { return systemEnabled; }
    public void setSystemEnabled(Boolean systemEnabled) { this.systemEnabled = systemEnabled; }
    public Boolean getCampaignEnabled() { return campaignEnabled; }
    public void setCampaignEnabled(Boolean campaignEnabled) { this.campaignEnabled = campaignEnabled; }
    public Boolean getDndEnabled() { return dndEnabled; }
    public void setDndEnabled(Boolean dndEnabled) { this.dndEnabled = dndEnabled; }
    public Integer getDndStartHour() { return dndStartHour; }
    public void setDndStartHour(Integer dndStartHour) { this.dndStartHour = dndStartHour; }
    public Integer getDndEndHour() { return dndEndHour; }
    public void setDndEndHour(Integer dndEndHour) { this.dndEndHour = dndEndHour; }
    public String getDigestMode() { return digestMode; }
    public void setDigestMode(String digestMode) { this.digestMode = digestMode; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
