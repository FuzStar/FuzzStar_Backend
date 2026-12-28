package com.fuzstar.backend.common.mq;

import com.fuzstar.backend.common.event.CommunityDomainEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

@Component
public class LocalOutboxMessageQueueGateway implements MessageQueueGateway {
    private final ApplicationEventPublisher eventPublisher;
    private final JsonMapper jsonMapper;

    public LocalOutboxMessageQueueGateway(ApplicationEventPublisher eventPublisher, JsonMapper jsonMapper) {
        this.eventPublisher = eventPublisher;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public String providerName() { return "LOCAL_OUTBOX"; }

    @Override
    public boolean isConfigured() { return true; }

    @Override
    @SuppressWarnings("unchecked")
    public void publish(String topic, String routingKey, String payloadJson) {
        try {
            Map<String, Object> body = jsonMapper.readValue(payloadJson, Map.class);
            eventPublisher.publishEvent(new CommunityDomainEvent(
                    routingKey == null || routingKey.isBlank() ? topic : routingKey,
                    null, "OUTBOX", topic, body));
        } catch (Exception e) {
            throw new IllegalStateException("Local outbox dispatch failed: " + e.getMessage(), e);
        }
    }
}
