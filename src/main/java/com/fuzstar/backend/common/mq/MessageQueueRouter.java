package com.fuzstar.backend.common.mq;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class MessageQueueRouter {
    private final DynamicConfigService configService;
    private final Map<String, MessageQueueGateway> gateways = new LinkedHashMap<>();

    public MessageQueueRouter(DynamicConfigService configService, List<MessageQueueGateway> gatewayList) {
        this.configService = configService;
        for (MessageQueueGateway g : gatewayList) {
            this.gateways.put(g.providerName().toUpperCase(Locale.ROOT), g);
        }
    }

    public MessageQueueGateway activeGateway() {
        String desired = "LOCAL_OUTBOX";
        try {
            String cfg = configService.getString("mq.provider");
            if (cfg != null && !cfg.isBlank()) {
                desired = cfg.trim().toUpperCase(Locale.ROOT);
            }
        } catch (Exception ignored) {
            desired = "LOCAL_OUTBOX";
        }
        MessageQueueGateway g = gateways.get(desired);
        if (g != null && g.isConfigured()) {
            return g;
        }
        return gateways.getOrDefault("LOCAL_OUTBOX", gateways.values().iterator().next());
    }

    public void publish(String topic, String routingKey, String payloadJson) {
        activeGateway().publish(topic, routingKey, payloadJson);
    }

    public Map<String, Object> listProviders() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (MessageQueueGateway g : gateways.values()) {
            items.add(Map.of(
                    "provider", g.providerName(),
                    "configured", g.isConfigured()
            ));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("activeProvider", activeGateway().providerName());
        out.put("providers", items);
        return out;
    }
}
