package com.fuzstar.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "fuzzstar.security")
public class SecurityProperties {
    /** Optional HMAC key for /api/** JSON response integrity signatures. Blank disables signing. */
    private String integrityKey = "";
    /** Comma-separated reverse proxy IPs/CIDRs allowed to supply X-Forwarded-For. */
    private String trustedProxies = "";
    /** Public site base URL used by branded transactional emails. */
    private String publicUrl = "https://fuzzstar.org";
    /** Optional dedicated AES key material for encrypting refresh-token cookies. Blank falls back to jwk-master-key. */
    private String cookieEncryptionKey = "";
    /** Optional previous AES key material for zero-downtime cookie key rotation (decrypt-only fallback). */
    private String cookieEncryptionPreviousKey = "";

    public String getIntegrityKey() { return integrityKey; }
    public void setIntegrityKey(String integrityKey) { this.integrityKey = integrityKey == null ? "" : integrityKey.trim(); }
    public String getTrustedProxies() { return trustedProxies; }
    public void setTrustedProxies(String trustedProxies) { this.trustedProxies = trustedProxies == null ? "" : trustedProxies; }
    public String getCookieEncryptionKey() { return cookieEncryptionKey; }
    public void setCookieEncryptionKey(String cookieEncryptionKey) {
        this.cookieEncryptionKey = cookieEncryptionKey == null ? "" : cookieEncryptionKey.trim();
    }
    public String getCookieEncryptionPreviousKey() { return cookieEncryptionPreviousKey; }
    public void setCookieEncryptionPreviousKey(String cookieEncryptionPreviousKey) {
        this.cookieEncryptionPreviousKey = cookieEncryptionPreviousKey == null ? "" : cookieEncryptionPreviousKey.trim();
    }
    public String getPublicUrl() { return publicUrl; }
    public void setPublicUrl(String publicUrl) {
        this.publicUrl = (publicUrl == null || publicUrl.isBlank()) ? "https://fuzzstar.org" : publicUrl.trim();
    }
}
