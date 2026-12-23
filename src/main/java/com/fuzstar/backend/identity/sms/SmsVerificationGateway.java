package com.fuzstar.backend.identity.sms;

/**
 * Pluggable SMS real-name verification SPI (DISABLED by default; ALIYUN / TENCENT adapters can be registered later).
 * Only SHA-256 phone_hash is stored on users; raw phone numbers are never persisted.
 */
public interface SmsVerificationGateway {
    String providerName();
    void sendCode(String phoneNumber, String otpCode);

    default boolean isConfigured() {
        return false;
    }

    default boolean supportsExternalVerify() {
        return false;
    }
}
