package com.fuzstar.backend.fursona.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@TableName("fursuit_logs")
public class FursuitLog {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long fursuitId;
    private Long ownerUserId;
    private String logType; // CARE_PRIVATE, OUTING_PUBLIC
    private String title;
    private String content;
    private Long conventionId;
    private LocalDate eventDate;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFursuitId() { return fursuitId; }
    public void setFursuitId(Long fursuitId) { this.fursuitId = fursuitId; }
    public Long getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
    public String getLogType() { return logType; }
    public void setLogType(String logType) { this.logType = logType; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public Long getConventionId() { return conventionId; }
    public void setConventionId(Long conventionId) { this.conventionId = conventionId; }
    public LocalDate getEventDate() { return eventDate; }
    public void setEventDate(LocalDate eventDate) { this.eventDate = eventDate; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
