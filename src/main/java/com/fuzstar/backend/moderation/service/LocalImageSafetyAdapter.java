package com.fuzstar.backend.moderation.service;

import org.springframework.stereotype.Component;

@Component
public class LocalImageSafetyAdapter implements ImageSafetyGateway {
    @Override
    public String providerName() {
        return "LOCAL_ONLY";
    }

    @Override
    public ContentSafetyGateway.SafetyCheckResult checkImage(byte[] imageBytes, String mimeType) {
        return ContentSafetyGateway.SafetyCheckResult.pass();
    }
}
