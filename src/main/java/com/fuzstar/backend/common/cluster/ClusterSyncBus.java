package com.fuzstar.backend.common.cluster;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.qr.QrSseHub;
import com.fuzstar.backend.social.model.Notification;
import com.fuzstar.backend.social.service.NotificationSseHub;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Redis Pub/Sub cross-instance synchronization bus for SSE notifications and sensitive word cache reloads.
 */
@Component
public class ClusterSyncBus {
    public static final String CHANNEL = "fs:cluster:events";
    private static final Logger log = LoggerFactory.getLogger(ClusterSyncBus.class);

    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;
    @Autowired(required = false)
    private StringRedisTemplate redis;
    @Autowired(required = false)
    @Lazy
    private NotificationSseHub sseHub;
    @Autowired(required = false)
    @Lazy
    private SensitiveWordSafetyAdapter safetyAdapter;
    @Autowired(required = false)
    @Lazy
    private QrSseHub qrSseHub;

    public ClusterSyncBus(DynamicConfigService configService, JsonMapper jsonMapper) {
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    public boolean publishSseNotification(Long userId, Notification notification) {
        if (redis == null || !isPubSubEnabled() || userId == null || notification == null) {
            return false;
        }
        try {
            Map<String, Object> msg = new LinkedHashMap<>();
            msg.put("type", "SSE_NOTIFY");
            msg.put("userId", userId);
            msg.put("notification", notification);
            redis.convertAndSend(CHANNEL, jsonMapper.writeValueAsString(msg));
            return true;
        } catch (Exception e) {
            log.warn("Cluster SSE broadcast failed, falling back to local push: {}", e.getMessage());
            return false;
        }
    }

    public boolean publishSensitiveWordReload() {
        if (redis == null || !isPubSubEnabled()) {
            return false;
        }
        try {
            String payload = jsonMapper.writeValueAsString(Map.of("type", "SENSITIVE_WORDS_RELOAD"));
            redis.convertAndSend(CHANNEL, payload);
            return true;
        } catch (Exception e) {
            log.warn("Cluster sensitive word reload broadcast failed: {}", e.getMessage());
            return false;
        }
    }

    public boolean publishQrStatus(String qrId, Map<String, Object> statusPayload) {
        if (redis == null || !isPubSubEnabled() || qrId == null || qrId.isBlank() || statusPayload == null) {
            return false;
        }
        try {
            Map<String, Object> msg = new LinkedHashMap<>();
            msg.put("type", "QR_STATUS");
            msg.put("qrId", qrId);
            msg.put("payload", statusPayload);
            redis.convertAndSend(CHANNEL, jsonMapper.writeValueAsString(msg));
            return true;
        } catch (Exception e) {
            log.warn("Cluster QR SSE broadcast failed, falling back to local push: {}", e.getMessage());
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    public void onMessage(String payload) {
        if (payload == null || payload.isBlank()) {
            return;
        }
        try {
            Map<String, Object> msg = jsonMapper.readValue(payload, Map.class);
            String type = msg.get("type") == null ? "" : String.valueOf(msg.get("type"));
            if ("SENSITIVE_WORDS_RELOAD".equals(type) && safetyAdapter != null) {
                safetyAdapter.reloadCustomWords();
            } else if ("SSE_NOTIFY".equals(type) && sseHub != null && msg.get("userId") != null && msg.get("notification") != null) {
                Long userId = Long.parseLong(String.valueOf(msg.get("userId")));
                Notification n = jsonMapper.convertValue(msg.get("notification"), Notification.class);
                sseHub.pushLocal(userId, n);
            } else if ("QR_STATUS".equals(type) && qrSseHub != null && msg.get("qrId") != null && msg.get("payload") instanceof Map<?, ?> qrPayload) {
                qrSseHub.pushLocal(String.valueOf(msg.get("qrId")), (Map<String, Object>) qrPayload);
            }
        } catch (Exception e) {
            log.warn("Failed to process cluster sync message: {}", e.getMessage());
        }
    }

    private boolean isPubSubEnabled() {
        try {
            return configService.getBoolean("cluster.pubsub.enabled");
        } catch (Exception e) {
            return false;
        }
    }
}
