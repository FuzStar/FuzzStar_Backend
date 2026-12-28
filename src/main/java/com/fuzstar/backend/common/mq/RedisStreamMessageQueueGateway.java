package com.fuzstar.backend.common.mq;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Persistent Redis Stream MQ adapter (works out of the box with existing Redis 7).
 */
@Component
public class RedisStreamMessageQueueGateway implements MessageQueueGateway {
    private final DynamicConfigService configService;
    @Autowired(required = false)
    private StringRedisTemplate redis;

    public RedisStreamMessageQueueGateway(DynamicConfigService configService) {
        this.configService = configService;
    }

    @Override
    public String providerName() { return "REDIS_STREAM"; }

    @Override
    public boolean isConfigured() { return redis != null; }

    @Override
    public void publish(String topic, String routingKey, String payloadJson) {
        if (redis == null) {
            throw new IllegalStateException("Redis is not available for REDIS_STREAM MQ");
        }
        String streamKey = safePrefix() + (topic == null ? "events" : topic);
        RecordId id = redis.opsForStream().add(StreamRecords.string(Map.of(
                "routingKey", routingKey == null ? "" : routingKey,
                "payload", payloadJson == null ? "{}" : payloadJson
        )).withStreamKey(streamKey));
        if (id == null) {
            throw new IllegalStateException("Redis Stream append returned null id");
        }
        try {
            long maxLen = configService.getLong("mq.redis_stream.maxlen");
            if (maxLen > 0) {
                redis.opsForStream().trim(streamKey, maxLen, true);
            }
        } catch (Exception ignored) {
            // Trim is best-effort
        }
    }

    private String safePrefix() {
        try {
            String p = configService.getString("mq.topic.prefix");
            return p == null || p.isBlank() ? "fuzzstar." : p.trim();
        } catch (Exception e) {
            return "fuzzstar.";
        }
    }
}
