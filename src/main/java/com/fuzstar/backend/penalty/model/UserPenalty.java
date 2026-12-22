package com.fuzstar.backend.penalty.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "user_penalties", autoResultMap = true)
public class UserPenalty {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String penaltyType; // BAN, MUTE, FORCE_OFFLINE, FEATURE_RESTRICTION
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> restrictedFeatures;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> unbanMethods; // VERIFICATION, PASSWORD_RESET, WAIT_EXPIRY, APPEAL, IRREVOCABLE, PLEDGE
    private String status; // ACTIVE, LIFTED, EXPIRED
    private String reason;
    private String evidenceRef;
    private Long operatorId;
    private OffsetDateTime expiresAt;
    private OffsetDateTime liftedAt;
    private String liftedByMethod;
    private Long liftedByOperatorId;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getPenaltyType() { return penaltyType; }
    public void setPenaltyType(String penaltyType) { this.penaltyType = penaltyType; }
    public List<String> getRestrictedFeatures() { return restrictedFeatures; }
    public void setRestrictedFeatures(List<String> restrictedFeatures) { this.restrictedFeatures = restrictedFeatures; }
    public List<String> getUnbanMethods() { return unbanMethods; }
    public void setUnbanMethods(List<String> unbanMethods) { this.unbanMethods = unbanMethods; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getEvidenceRef() { return evidenceRef; }
    public void setEvidenceRef(String evidenceRef) { this.evidenceRef = evidenceRef; }
    public Long getOperatorId() { return operatorId; }
    public void setOperatorId(Long operatorId) { this.operatorId = operatorId; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(OffsetDateTime expiresAt) { this.expiresAt = expiresAt; }
    public OffsetDateTime getLiftedAt() { return liftedAt; }
    public void setLiftedAt(OffsetDateTime liftedAt) { this.liftedAt = liftedAt; }
    public String getLiftedByMethod() { return liftedByMethod; }
    public void setLiftedByMethod(String liftedByMethod) { this.liftedByMethod = liftedByMethod; }
    public Long getLiftedByOperatorId() { return liftedByOperatorId; }
    public void setLiftedByOperatorId(Long liftedByOperatorId) { this.liftedByOperatorId = liftedByOperatorId; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
