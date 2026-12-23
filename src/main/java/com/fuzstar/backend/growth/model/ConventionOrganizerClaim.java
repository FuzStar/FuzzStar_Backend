package com.fuzstar.backend.growth.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("convention_organizer_claims")
public class ConventionOrganizerClaim {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long conventionId;
    private Long applicantUserId;
    private String officialPlatform;
    private String officialProfileUrl;
    private String challengeCode;
    private OffsetDateTime challengeExpiresAt;
    private String status;
    private Long reviewerId;
    private String reviewNote;
    private OffsetDateTime createdAt;
    private OffsetDateTime reviewedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getConventionId() { return conventionId; }
    public void setConventionId(Long conventionId) { this.conventionId = conventionId; }
    public Long getApplicantUserId() { return applicantUserId; }
    public void setApplicantUserId(Long applicantUserId) { this.applicantUserId = applicantUserId; }
    public String getOfficialPlatform() { return officialPlatform; }
    public void setOfficialPlatform(String officialPlatform) { this.officialPlatform = officialPlatform; }
    public String getOfficialProfileUrl() { return officialProfileUrl; }
    public void setOfficialProfileUrl(String officialProfileUrl) { this.officialProfileUrl = officialProfileUrl; }
    public String getChallengeCode() { return challengeCode; }
    public void setChallengeCode(String challengeCode) { this.challengeCode = challengeCode; }
    public OffsetDateTime getChallengeExpiresAt() { return challengeExpiresAt; }
    public void setChallengeExpiresAt(OffsetDateTime challengeExpiresAt) { this.challengeExpiresAt = challengeExpiresAt; }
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
