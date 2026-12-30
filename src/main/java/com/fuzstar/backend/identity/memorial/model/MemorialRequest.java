package com.fuzstar.backend.identity.memorial.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@TableName("memorial_requests")
public class MemorialRequest {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long targetUserId;
    private Long requesterUserId;
    private String requesterEmail;
    private String relationship;
    private String requestType;
    private String reason;
    private Long evidenceMediaId;
    private LocalDate memorialDate;
    private String epitaph;
    private String status;
    private Long approvalRequestId;
    private Long reviewedBy;
    private String reviewNote;
    private OffsetDateTime evidenceExpiresAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTargetUserId() { return targetUserId; }
    public void setTargetUserId(Long targetUserId) { this.targetUserId = targetUserId; }
    public Long getRequesterUserId() { return requesterUserId; }
    public void setRequesterUserId(Long requesterUserId) { this.requesterUserId = requesterUserId; }
    public String getRequesterEmail() { return requesterEmail; }
    public void setRequesterEmail(String requesterEmail) { this.requesterEmail = requesterEmail; }
    public String getRelationship() { return relationship; }
    public void setRelationship(String relationship) { this.relationship = relationship; }
    public String getRequestType() { return requestType; }
    public void setRequestType(String requestType) { this.requestType = requestType; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Long getEvidenceMediaId() { return evidenceMediaId; }
    public void setEvidenceMediaId(Long evidenceMediaId) { this.evidenceMediaId = evidenceMediaId; }
    public LocalDate getMemorialDate() { return memorialDate; }
    public void setMemorialDate(LocalDate memorialDate) { this.memorialDate = memorialDate; }
    public String getEpitaph() { return epitaph; }
    public void setEpitaph(String epitaph) { this.epitaph = epitaph; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getApprovalRequestId() { return approvalRequestId; }
    public void setApprovalRequestId(Long approvalRequestId) { this.approvalRequestId = approvalRequestId; }
    public Long getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(Long reviewedBy) { this.reviewedBy = reviewedBy; }
    public String getReviewNote() { return reviewNote; }
    public void setReviewNote(String reviewNote) { this.reviewNote = reviewNote; }
    public OffsetDateTime getEvidenceExpiresAt() { return evidenceExpiresAt; }
    public void setEvidenceExpiresAt(OffsetDateTime evidenceExpiresAt) { this.evidenceExpiresAt = evidenceExpiresAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
