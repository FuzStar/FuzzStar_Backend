package com.fuzstar.backend.compliance.age.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("user_age_profiles")
public class UserAgeProfile {
    @TableId(type = IdType.INPUT)
    private Long userId;
    private Integer birthYear;
    private Integer birthMonth;
    private String ageTier;
    private String verificationSource;
    private String verificationProofHash;
    private Boolean teenModeEnabled;
    private String guardianPinHash;
    private OffsetDateTime lockedAt;
    private OffsetDateTime updatedAt;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Integer getBirthYear() { return birthYear; }
    public void setBirthYear(Integer birthYear) { this.birthYear = birthYear; }
    public Integer getBirthMonth() { return birthMonth; }
    public void setBirthMonth(Integer birthMonth) { this.birthMonth = birthMonth; }
    public String getAgeTier() { return ageTier; }
    public void setAgeTier(String ageTier) { this.ageTier = ageTier; }
    public String getVerificationSource() { return verificationSource; }
    public void setVerificationSource(String verificationSource) { this.verificationSource = verificationSource; }
    public String getVerificationProofHash() { return verificationProofHash; }
    public void setVerificationProofHash(String verificationProofHash) { this.verificationProofHash = verificationProofHash; }
    public Boolean getTeenModeEnabled() { return teenModeEnabled; }
    public void setTeenModeEnabled(Boolean teenModeEnabled) { this.teenModeEnabled = teenModeEnabled; }
    public String getGuardianPinHash() { return guardianPinHash; }
    public void setGuardianPinHash(String guardianPinHash) { this.guardianPinHash = guardianPinHash; }
    public OffsetDateTime getLockedAt() { return lockedAt; }
    public void setLockedAt(OffsetDateTime lockedAt) { this.lockedAt = lockedAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
