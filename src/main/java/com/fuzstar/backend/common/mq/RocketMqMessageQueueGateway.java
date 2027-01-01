package com.fuzstar.backend.common.mq;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Reserved Apache RocketMQ adapter. Configure mq.rocketmq.namesrv_addr and plug RocketMQTemplate here.
 */
@Component
public class RocketMqMessageQueueGateway implements MessageQueueGateway {
    private static final Logger log = LoggerFactory.getLogger(RocketMqMessageQueueGateway.class);
    private final DynamicConfigService configService;

    public RocketMqMessageQueueGateway(DynamicConfigService configService) {
        this.configService = configService;
    }

    @Override
    public String providerName() { return "ROCKETMQ"; }

    @Override
    public boolean isConfigured() {
        try {
            String addr = configService.getString("mq.rocketmq.namesrv_addr");
            return addr != null && !addr.isBlank();
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void publish(String topic, String routingKey, String payloadJson) {
        if (!isConfigured()) {
            throw new IllegalStateException("RocketMQ adapter is not configured (mq.rocketmq.namesrv_addr)");
        }
        log.error("[ROCKETMQ-UNWIRED] Refusing silent drop for topic={} tag={}", topic, routingKey);
        throw new UnsupportedOperationException("RocketMQ client driver is not wired; refusing silent message drop");
    }
}
