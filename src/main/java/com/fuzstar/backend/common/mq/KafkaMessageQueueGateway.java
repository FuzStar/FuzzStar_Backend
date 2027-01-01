package com.fuzstar.backend.common.mq;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Reserved Apache Kafka MQ adapter. Configure mq.kafka.bootstrap_servers and plug KafkaTemplate here.
 */
@Component
public class KafkaMessageQueueGateway implements MessageQueueGateway {
    private static final Logger log = LoggerFactory.getLogger(KafkaMessageQueueGateway.class);
    private final DynamicConfigService configService;

    public KafkaMessageQueueGateway(DynamicConfigService configService) {
        this.configService = configService;
    }

    @Override
    public String providerName() { return "KAFKA"; }

    @Override
    public boolean isConfigured() {
        try {
            String addr = configService.getString("mq.kafka.bootstrap_servers");
            return addr != null && !addr.isBlank();
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void publish(String topic, String routingKey, String payloadJson) {
        if (!isConfigured()) {
            throw new IllegalStateException("Kafka adapter is not configured (mq.kafka.bootstrap_servers)");
        }
        log.error("[KAFKA-UNWIRED] Refusing silent drop for topic={} routingKey={}", topic, routingKey);
        throw new UnsupportedOperationException("Kafka client driver is not wired; refusing silent message drop");
    }
}
