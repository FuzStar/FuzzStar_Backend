package com.fuzstar.backend.dm.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("dm_conversations")
public class DmConversation {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userAId;
    private Long userBId;
    private String state;
    private Long introSenderId;
    private Long introMessageId;
    private String unlockedReason;
    private OffsetDateTime unlockedAt;
    private OffsetDateTime lastMessageAt;
    private Integer version;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserAId() { return userAId; }
    public void setUserAId(Long userAId) { this.userAId = userAId; }
    public Long getUserBId() { return userBId; }
    public void setUserBId(Long userBId) { this.userBId = userBId; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public Long getIntroSenderId() { return introSenderId; }
    public void setIntroSenderId(Long introSenderId) { this.introSenderId = introSenderId; }
    public Long getIntroMessageId() { return introMessageId; }
    public void setIntroMessageId(Long introMessageId) { this.introMessageId = introMessageId; }
    public String getUnlockedReason() { return unlockedReason; }
    public void setUnlockedReason(String unlockedReason) { this.unlockedReason = unlockedReason; }
    public OffsetDateTime getUnlockedAt() { return unlockedAt; }
    public void setUnlockedAt(OffsetDateTime unlockedAt) { this.unlockedAt = unlockedAt; }
    public OffsetDateTime getLastMessageAt() { return lastMessageAt; }
    public void setLastMessageAt(OffsetDateTime lastMessageAt) { this.lastMessageAt = lastMessageAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }

    public Long otherParty(Long userId) {
        return userAId.equals(userId) ? userBId : userAId;
    }
}
