package com.fuzstar.backend.forum.model;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("forum_user_trust_levels")
public class ForumUserTrustLevel {
    @TableId
    private Long userId;
    private Integer trustLevel;
    private Integer topicsEntered;
    private Integer postsRead;
    private Integer likesReceived;
    private Integer postsCreated;
    private Boolean manualLocked;
    private OffsetDateTime computedAt;
    private OffsetDateTime updatedAt;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Integer getTrustLevel() { return trustLevel; }
    public void setTrustLevel(Integer trustLevel) { this.trustLevel = trustLevel; }
    public Integer getTopicsEntered() { return topicsEntered; }
    public void setTopicsEntered(Integer topicsEntered) { this.topicsEntered = topicsEntered; }
    public Integer getPostsRead() { return postsRead; }
    public void setPostsRead(Integer postsRead) { this.postsRead = postsRead; }
    public Integer getLikesReceived() { return likesReceived; }
    public void setLikesReceived(Integer likesReceived) { this.likesReceived = likesReceived; }
    public Integer getPostsCreated() { return postsCreated; }
    public void setPostsCreated(Integer postsCreated) { this.postsCreated = postsCreated; }
    public Boolean getManualLocked() { return manualLocked; }
    public void setManualLocked(Boolean manualLocked) { this.manualLocked = manualLocked; }
    public OffsetDateTime getComputedAt() { return computedAt; }
    public void setComputedAt(OffsetDateTime computedAt) { this.computedAt = computedAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
