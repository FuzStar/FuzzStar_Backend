package com.fuzstar.backend.moderation.service;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ImageSafetyRouter {
    private final DynamicConfigService configService;
    private final Map<String, ImageSafetyGateway> gateways;

    public ImageSafetyRouter(DynamicConfigService configService, List<ImageSafetyGateway> list) {
        this.configService = configService;
        this.gateways = list.stream()
                .collect(Collectors.toMap(g -> g.providerName().toUpperCase(), Function.identity()));
    }

    public ImageSafetyGateway activeGateway() {
        String provider = configService.getString("moderation.image_safety.provider").trim().toUpperCase();
        return gateways.getOrDefault(provider, gateways.get("LOCAL_ONLY"));
    }

    public ContentSafetyGateway.SafetyCheckResult checkImage(byte[] bytes, String mimeType) {
        return activeGateway().checkImage(bytes, mimeType);
    }
}
