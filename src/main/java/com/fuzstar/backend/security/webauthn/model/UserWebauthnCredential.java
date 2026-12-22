package com.fuzstar.backend.security.webauthn.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("user_webauthn_credentials")
public class UserWebauthnCredential {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String credentialId;
    private String label;
    private String publicKeySpkiB64;
    private String algorithm; // ES256, RS256
    private Long signCount;
    private OffsetDateTime createdAt;
    private OffsetDateTime lastUsedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getCredentialId() { return credentialId; }
    public void setCredentialId(String credentialId) { this.credentialId = credentialId; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getPublicKeySpkiB64() { return publicKeySpkiB64; }
    public void setPublicKeySpkiB64(String publicKeySpkiB64) { this.publicKeySpkiB64 = publicKeySpkiB64; }
    public String getAlgorithm() { return algorithm; }
    public void setAlgorithm(String algorithm) { this.algorithm = algorithm; }
    public Long getSignCount() { return signCount; }
    public void setSignCount(Long signCount) { this.signCount = signCount; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getLastUsedAt() { return lastUsedAt; }
    public void setLastUsedAt(OffsetDateTime lastUsedAt) { this.lastUsedAt = lastUsedAt; }
}
