package com.fuzstar.backend.compliance.legal.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("user_legal_consents")
public class UserLegalConsent {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String docType;
    private String docVersion;
    private String contentSha256;
    private String ipMasked;
    private String userAgent;
    private OffsetDateTime consentedAt;
    private OffsetDateTime withdrawnAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getDocType() { return docType; }
    public void setDocType(String docType) { this.docType = docType; }
    public String getDocVersion() { return docVersion; }
    public void setDocVersion(String docVersion) { this.docVersion = docVersion; }
    public String getContentSha256() { return contentSha256; }
    public void setContentSha256(String contentSha256) { this.contentSha256 = contentSha256; }
    public String getIpMasked() { return ipMasked; }
    public void setIpMasked(String ipMasked) { this.ipMasked = ipMasked; }
    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }
    public OffsetDateTime getConsentedAt() { return consentedAt; }
    public void setConsentedAt(OffsetDateTime consentedAt) { this.consentedAt = consentedAt; }
    public OffsetDateTime getWithdrawnAt() { return withdrawnAt; }
    public void setWithdrawnAt(OffsetDateTime withdrawnAt) { this.withdrawnAt = withdrawnAt; }
}
