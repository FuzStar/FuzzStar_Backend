package com.fuzstar.backend.dm.enhanced;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

@Service
public class DmEnhancedService {

    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;

    public DmEnhancedService(DynamicConfigService configService, JsonMapper jsonMapper) {
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    public Map<String, Object> getCapabilities() {
        return Map.of(
                "sseEnabled", configService.getBoolean("dm.sse.enabled", true),
                "readReceiptEnabled", configService.getBoolean("dm.read_receipt.enabled", true),
                "recallWindowSeconds", configService.getInt("dm.recall.window_seconds", 120),
                "icebreakerInternalCardAllowed", configService.getBoolean("dm.icebreaker.allow_internal_card", true),
                "allowedCardTypes", getAllowedCardTypes()
        );
    }

    public List<String> getAllowedCardTypes() {
        String raw = configService.getString("dm.icebreaker.allowed_card_types",
                "[\"ARTWORK_CLAIM\",\"MEETUP_INVITE\",\"FURSONA_REF\"]");
        try {
            return jsonMapper.readValue(raw, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of("ARTWORK_CLAIM", "MEETUP_INVITE", "FURSONA_REF");
        }
    }

    public void validateInternalCard(String cardType, Long cardRefId) {
        if (cardType == null || cardType.isBlank()) {
            return;
        }
        if (!configService.getBoolean("dm.icebreaker.allow_internal_card", true)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Internal cards in DM icebreakers are disabled");
        }
        String normalized = cardType.trim().toUpperCase();
        if (!getAllowedCardTypes().contains(normalized)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported icebreaker card type: " + normalized);
        }
        if (cardRefId == null || cardRefId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "cardRefId is required for internal cards");
        }
    }
}
