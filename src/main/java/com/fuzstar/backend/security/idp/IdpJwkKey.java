package com.fuzstar.backend.security.idp;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.JsonbStringTypeHandler;

import java.time.OffsetDateTime;

@TableName(value = "idp_jwk_keys", autoResultMap = true)
public class IdpJwkKey {
    @TableId
    private String kid;
    private String algorithm;
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String publicJwk;
    private String encryptedPrivateJwk;
    private String status; // ACTIVE, GRACE, RETIRED
    private OffsetDateTime createdAt;
    private OffsetDateTime rotatedAt;

    public String getKid() { return kid; }
    public void setKid(String kid) { this.kid = kid; }
    public String getAlgorithm() { return algorithm; }
    public void setAlgorithm(String algorithm) { this.algorithm = algorithm; }
    public String getPublicJwk() { return publicJwk; }
    public void setPublicJwk(String publicJwk) { this.publicJwk = publicJwk; }
    public String getEncryptedPrivateJwk() { return encryptedPrivateJwk; }
    public void setEncryptedPrivateJwk(String encryptedPrivateJwk) { this.encryptedPrivateJwk = encryptedPrivateJwk; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getRotatedAt() { return rotatedAt; }
    public void setRotatedAt(OffsetDateTime rotatedAt) { this.rotatedAt = rotatedAt; }
}
