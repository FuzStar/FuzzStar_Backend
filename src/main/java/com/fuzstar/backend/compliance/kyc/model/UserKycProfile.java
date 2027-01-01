package com.fuzstar.backend.compliance.kyc.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("user_kyc_profiles")
public class UserKycProfile {
    @TableId(type = IdType.INPUT)
    private Long userId;
    private String provider;
    private String kycLevel;
    private String status;
    private String subjectHash;
    private String maskedName;
    private String idTail4;
    private String encryptedProviderToken;
    private OffsetDateTime verifiedAt;
    private OffsetDateTime expiresAt;
    private OffsetDateTime updatedAt;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getKycLevel() { return kycLevel; }
    public void setKycLevel(String kycLevel) { this.kycLevel = kycLevel; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getSubjectHash() { return subjectHash; }
    public void setSubjectHash(String subjectHash) { this.subjectHash = subjectHash; }
    public String getMaskedName() { return maskedName; }
    public void setMaskedName(String maskedName) { this.maskedName = maskedName; }
    public String getIdTail4() { return idTail4; }
    public void setIdTail4(String idTail4) { this.idTail4 = idTail4; }
    public String getEncryptedProviderToken() { return encryptedProviderToken; }
    public void setEncryptedProviderToken(String encryptedProviderToken) { this.encryptedProviderToken = encryptedProviderToken; }
    public OffsetDateTime getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(OffsetDateTime verifiedAt) { this.verifiedAt = verifiedAt; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(OffsetDateTime expiresAt) { this.expiresAt = expiresAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
