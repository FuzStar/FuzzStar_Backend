package com.fuzstar.backend.identity.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("account_deletion_requests")
public class AccountDeletionRequest {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String status; // COOLING_OFF, CANCELLED, COMPLETED
    private String disclaimerVersion;
    private OffsetDateTime disclaimerAcceptedAt;
    private String verifiedBy; // PASSWORD, EMAIL_OTP
    private OffsetDateTime requestedAt;
    private OffsetDateTime executeAfter;
    private OffsetDateTime cancelledAt;
    private OffsetDateTime completedAt;
    private String requestIpHash;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDisclaimerVersion() { return disclaimerVersion; }
    public void setDisclaimerVersion(String disclaimerVersion) { this.disclaimerVersion = disclaimerVersion; }
    public OffsetDateTime getDisclaimerAcceptedAt() { return disclaimerAcceptedAt; }
    public void setDisclaimerAcceptedAt(OffsetDateTime disclaimerAcceptedAt) { this.disclaimerAcceptedAt = disclaimerAcceptedAt; }
    public String getVerifiedBy() { return verifiedBy; }
    public void setVerifiedBy(String verifiedBy) { this.verifiedBy = verifiedBy; }
    public OffsetDateTime getRequestedAt() { return requestedAt; }
    public void setRequestedAt(OffsetDateTime requestedAt) { this.requestedAt = requestedAt; }
    public OffsetDateTime getExecuteAfter() { return executeAfter; }
    public void setExecuteAfter(OffsetDateTime executeAfter) { this.executeAfter = executeAfter; }
    public OffsetDateTime getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(OffsetDateTime cancelledAt) { this.cancelledAt = cancelledAt; }
    public OffsetDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(OffsetDateTime completedAt) { this.completedAt = completedAt; }
    public String getRequestIpHash() { return requestIpHash; }
    public void setRequestIpHash(String requestIpHash) { this.requestIpHash = requestIpHash; }
}
