package com.fuzstar.backend.growth.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.LongArrayTypeHandler;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "creator_verifications", autoResultMap = true)
public class CreatorVerification {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String creatorType;
    private String externalPlatform;
    private String externalProfileUrl;
    private String challengeCode;
    private OffsetDateTime challengeExpiresAt;
    @TableField(typeHandler = LongArrayTypeHandler.class)
    private List<Long> proofMediaIds;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> portfolioUrls;
    private String note;
    private String status;
    private Long reviewerId;
    private String reviewNote;
    private String revokeReason;
    private OffsetDateTime createdAt;
    private OffsetDateTime reviewedAt;
    private OffsetDateTime revokedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getCreatorType() { return creatorType; }
    public void setCreatorType(String creatorType) { this.creatorType = creatorType; }
    public String getExternalPlatform() { return externalPlatform; }
    public void setExternalPlatform(String externalPlatform) { this.externalPlatform = externalPlatform; }
    public String getExternalProfileUrl() { return externalProfileUrl; }
    public void setExternalProfileUrl(String externalProfileUrl) { this.externalProfileUrl = externalProfileUrl; }
    public String getChallengeCode() { return challengeCode; }
    public void setChallengeCode(String challengeCode) { this.challengeCode = challengeCode; }
    public OffsetDateTime getChallengeExpiresAt() { return challengeExpiresAt; }
    public void setChallengeExpiresAt(OffsetDateTime challengeExpiresAt) { this.challengeExpiresAt = challengeExpiresAt; }
    public List<Long> getProofMediaIds() { return proofMediaIds; }
    public void setProofMediaIds(List<Long> proofMediaIds) { this.proofMediaIds = proofMediaIds; }
    public List<String> getPortfolioUrls() { return portfolioUrls; }
    public void setPortfolioUrls(List<String> portfolioUrls) { this.portfolioUrls = portfolioUrls; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getReviewerId() { return reviewerId; }
    public void setReviewerId(Long reviewerId) { this.reviewerId = reviewerId; }
    public String getReviewNote() { return reviewNote; }
    public void setReviewNote(String reviewNote) { this.reviewNote = reviewNote; }
    public String getRevokeReason() { return revokeReason; }
    public void setRevokeReason(String revokeReason) { this.revokeReason = revokeReason; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(OffsetDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
    public OffsetDateTime getRevokedAt() { return revokedAt; }
    public void setRevokedAt(OffsetDateTime revokedAt) { this.revokedAt = revokedAt; }
}
