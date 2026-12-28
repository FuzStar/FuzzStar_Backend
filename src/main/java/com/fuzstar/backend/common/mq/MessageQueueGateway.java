package com.fuzstar.backend.common.mq;

/**
 * Pluggable message queue gateway SPI.
 * Active implementation is selected dynamically via system_configs key "mq.provider".
 */
public interface MessageQueueGateway {
    String providerName();
    boolean isConfigured();
    void publish(String topic, String routingKey, String payloadJson);
}
