package com.fuzstar.backend.moderation.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("moderation_tasks")
public class ModerationTask {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String targetType; // ARTWORK, COMMENT, MEDIA
    private Long targetId;
    private String status; // PENDING, APPROVED, REJECTED
    private String reason;
    private Long reviewerId;
    private Long claimedBy;
    private OffsetDateTime claimedExpiresAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime reviewedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public Long getTargetId() { return targetId; }
    public void setTargetId(Long targetId) { this.targetId = targetId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Long getReviewerId() { return reviewerId; }
    public void setReviewerId(Long reviewerId) { this.reviewerId = reviewerId; }
    public Long getClaimedBy() { return claimedBy; }
    public void setClaimedBy(Long claimedBy) { this.claimedBy = claimedBy; }
    public OffsetDateTime getClaimedExpiresAt() { return claimedExpiresAt; }
    public void setClaimedExpiresAt(OffsetDateTime claimedExpiresAt) { this.claimedExpiresAt = claimedExpiresAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(OffsetDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
}
