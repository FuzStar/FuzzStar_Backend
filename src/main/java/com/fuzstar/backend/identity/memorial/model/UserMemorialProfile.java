package com.fuzstar.backend.identity.memorial.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@TableName("user_memorial_profiles")
public class UserMemorialProfile {
    @TableId(type = IdType.INPUT)
    private Long userId;
    private OffsetDateTime memorializedAt;
    private LocalDate memorialDate;
    private String epitaph;
    private Long legacyContactUserId;
    private Boolean noindex;
    private Long approvedByRequesterId;
    private Long approvedByReviewerId;
    private Long approvalRequestId;
    private OffsetDateTime updatedAt;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public OffsetDateTime getMemorializedAt() { return memorializedAt; }
    public void setMemorializedAt(OffsetDateTime memorializedAt) { this.memorializedAt = memorializedAt; }
    public LocalDate getMemorialDate() { return memorialDate; }
    public void setMemorialDate(LocalDate memorialDate) { this.memorialDate = memorialDate; }
    public String getEpitaph() { return epitaph; }
    public void setEpitaph(String epitaph) { this.epitaph = epitaph; }
    public Long getLegacyContactUserId() { return legacyContactUserId; }
    public void setLegacyContactUserId(Long legacyContactUserId) { this.legacyContactUserId = legacyContactUserId; }
    public Boolean getNoindex() { return noindex; }
    public void setNoindex(Boolean noindex) { this.noindex = noindex; }
    public Long getApprovedByRequesterId() { return approvedByRequesterId; }
    public void setApprovedByRequesterId(Long approvedByRequesterId) { this.approvedByRequesterId = approvedByRequesterId; }
    public Long getApprovedByReviewerId() { return approvedByReviewerId; }
    public void setApprovedByReviewerId(Long approvedByReviewerId) { this.approvedByReviewerId = approvedByReviewerId; }
    public Long getApprovalRequestId() { return approvalRequestId; }
    public void setApprovalRequestId(Long approvalRequestId) { this.approvalRequestId = approvalRequestId; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
