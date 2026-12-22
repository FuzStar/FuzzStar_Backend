package com.fuzstar.backend.moderation.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.LongArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "content_appeals", autoResultMap = true)
public class ContentAppeal {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String targetType; // ARTWORK, COMMENT
    private Long targetId;
    private String reason;
    @TableField(typeHandler = LongArrayTypeHandler.class)
    private List<Long> proofMediaIds;
    private String status; // PENDING, APPROVED, REJECTED
    private Long reviewerId;
    private String reviewNote;
    private OffsetDateTime createdAt;
    private OffsetDateTime reviewedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public Long getTargetId() { return targetId; }
    public void setTargetId(Long targetId) { this.targetId = targetId; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public List<Long> getProofMediaIds() { return proofMediaIds; }
    public void setProofMediaIds(List<Long> proofMediaIds) { this.proofMediaIds = proofMediaIds; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getReviewerId() { return reviewerId; }
    public void setReviewerId(Long reviewerId) { this.reviewerId = reviewerId; }
    public String getReviewNote() { return reviewNote; }
    public void setReviewNote(String reviewNote) { this.reviewNote = reviewNote; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(OffsetDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
}
