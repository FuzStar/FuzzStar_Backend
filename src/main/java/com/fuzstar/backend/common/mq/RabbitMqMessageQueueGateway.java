package com.fuzstar.backend.common.mq;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Reserved RabbitMQ AMQP adapter. Configure mq.rabbitmq.uri and plug RabbitTemplate here.
 */
@Component
public class RabbitMqMessageQueueGateway implements MessageQueueGateway {
    private static final Logger log = LoggerFactory.getLogger(RabbitMqMessageQueueGateway.class);
    private final DynamicConfigService configService;

    public RabbitMqMessageQueueGateway(DynamicConfigService configService) {
        this.configService = configService;
    }

    @Override
    public String providerName() { return "RABBITMQ"; }

    @Override
    public boolean isConfigured() {
        try {
            String uri = configService.getString("mq.rabbitmq.uri");
            return uri != null && !uri.isBlank();
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void publish(String topic, String routingKey, String payloadJson) {
        if (!isConfigured()) {
            throw new IllegalStateException("RabbitMQ adapter is not configured (mq.rabbitmq.uri)");
        }
        log.error("[RABBITMQ-UNWIRED] Refusing silent drop for exchange={} routingKey={}", topic, routingKey);
        throw new UnsupportedOperationException("RabbitMQ client driver is not wired; refusing silent message drop");
    }
}
