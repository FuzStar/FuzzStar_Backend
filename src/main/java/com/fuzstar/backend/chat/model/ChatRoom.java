package com.fuzstar.backend.chat.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("chat_rooms")
public class ChatRoom {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String roomKey;
    private String roomType;
    private String title;
    private String description;
    private Long ownerId;
    private String minAgePolicy;
    private Integer slowModeSeconds;
    private Integer maxMembers;
    private Boolean allowImages;
    private Boolean allowLinks;
    private String status;
    private OffsetDateTime expiresAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRoomKey() { return roomKey; }
    public void setRoomKey(String roomKey) { this.roomKey = roomKey; }
    public String getRoomType() { return roomType; }
    public void setRoomType(String roomType) { this.roomType = roomType; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Long getOwnerId() { return ownerId; }
    public void setOwnerId(Long ownerId) { this.ownerId = ownerId; }
    public String getMinAgePolicy() { return minAgePolicy; }
    public void setMinAgePolicy(String minAgePolicy) { this.minAgePolicy = minAgePolicy; }
    public Integer getSlowModeSeconds() { return slowModeSeconds; }
    public void setSlowModeSeconds(Integer slowModeSeconds) { this.slowModeSeconds = slowModeSeconds; }
    public Integer getMaxMembers() { return maxMembers; }
    public void setMaxMembers(Integer maxMembers) { this.maxMembers = maxMembers; }
    public Boolean getAllowImages() { return allowImages; }
    public void setAllowImages(Boolean allowImages) { this.allowImages = allowImages; }
    public Boolean getAllowLinks() { return allowLinks; }
    public void setAllowLinks(Boolean allowLinks) { this.allowLinks = allowLinks; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(OffsetDateTime expiresAt) { this.expiresAt = expiresAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
