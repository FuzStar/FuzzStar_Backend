package com.fuzstar.backend.moderation.service;

/**
 * Pluggable image safety SPI (active: LOCAL_ONLY; reserved: ALIYUN / TENCENT cloud moderation).
 */
public interface ImageSafetyGateway {
    String providerName();
    ContentSafetyGateway.SafetyCheckResult checkImage(byte[] imageBytes, String mimeType);
}
