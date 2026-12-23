package com.fuzstar.backend.compliance.copyright.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.LongArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "copyright_takedowns", autoResultMap = true)
public class CopyrightTakedown {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long claimantUserId;
    private String claimantName;
    private String claimantContact;
    private String targetType;
    private Long targetId;
    private String originalWorkUrl;
    @TableField(typeHandler = LongArrayTypeHandler.class)
    private List<Long> proofMediaIds;
    private String statement;
    private String status;
    private Long reviewerId;
    private String reviewNote;
    private Long counterNoticeUserId;
    private String counterNoticeStatement;
    private OffsetDateTime counterNoticeAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime reviewedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getClaimantUserId() { return claimantUserId; }
    public void setClaimantUserId(Long claimantUserId) { this.claimantUserId = claimantUserId; }
    public String getClaimantName() { return claimantName; }
    public void setClaimantName(String claimantName) { this.claimantName = claimantName; }
    public String getClaimantContact() { return claimantContact; }
    public void setClaimantContact(String claimantContact) { this.claimantContact = claimantContact; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public Long getTargetId() { return targetId; }
    public void setTargetId(Long targetId) { this.targetId = targetId; }
    public String getOriginalWorkUrl() { return originalWorkUrl; }
    public void setOriginalWorkUrl(String originalWorkUrl) { this.originalWorkUrl = originalWorkUrl; }
    public List<Long> getProofMediaIds() { return proofMediaIds; }
    public void setProofMediaIds(List<Long> proofMediaIds) { this.proofMediaIds = proofMediaIds; }
    public String getStatement() { return statement; }
    public void setStatement(String statement) { this.statement = statement; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getReviewerId() { return reviewerId; }
    public void setReviewerId(Long reviewerId) { this.reviewerId = reviewerId; }
    public String getReviewNote() { return reviewNote; }
    public void setReviewNote(String reviewNote) { this.reviewNote = reviewNote; }
    public Long getCounterNoticeUserId() { return counterNoticeUserId; }
    public void setCounterNoticeUserId(Long counterNoticeUserId) { this.counterNoticeUserId = counterNoticeUserId; }
    public String getCounterNoticeStatement() { return counterNoticeStatement; }
    public void setCounterNoticeStatement(String counterNoticeStatement) { this.counterNoticeStatement = counterNoticeStatement; }
    public OffsetDateTime getCounterNoticeAt() { return counterNoticeAt; }
    public void setCounterNoticeAt(OffsetDateTime counterNoticeAt) { this.counterNoticeAt = counterNoticeAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(OffsetDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
}
