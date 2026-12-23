package com.fuzstar.backend.engagement.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("user_cw_preferences")
public class UserCwPreference {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String cwTag;
    private String action;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getCwTag() { return cwTag; }
    public void setCwTag(String cwTag) { this.cwTag = cwTag; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
