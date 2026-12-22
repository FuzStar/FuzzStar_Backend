package com.fuzstar.backend.identity.model;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("user_privacy_settings")
public class UserPrivacySetting {
    @TableId
    private Long userId;
    private String profileVisibility; // PUBLIC, FOLLOWERS_ONLY, PRIVATE
    private String commentPermission; // EVERYONE, FOLLOWERS_ONLY, NOBODY
    private String fursonaTagApproval; // AUTO_APPROVE, REQUIRE_APPROVAL
    private Boolean defaultWatermarkOn;
    private OffsetDateTime updatedAt;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getProfileVisibility() { return profileVisibility; }
    public void setProfileVisibility(String profileVisibility) { this.profileVisibility = profileVisibility; }
    public String getCommentPermission() { return commentPermission; }
    public void setCommentPermission(String commentPermission) { this.commentPermission = commentPermission; }
    public String getFursonaTagApproval() { return fursonaTagApproval; }
    public void setFursonaTagApproval(String fursonaTagApproval) { this.fursonaTagApproval = fursonaTagApproval; }
    public Boolean getDefaultWatermarkOn() { return defaultWatermarkOn; }
    public void setDefaultWatermarkOn(Boolean defaultWatermarkOn) { this.defaultWatermarkOn = defaultWatermarkOn; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
