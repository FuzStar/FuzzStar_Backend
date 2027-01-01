package com.fuzstar.backend.dm.enhanced;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class DmSseHub {

    public static final String REDIS_CHANNEL = "fs:dm:broadcast";
    private static final Logger log = LoggerFactory.getLogger(DmSseHub.class);

    private final String instanceId = UUID.randomUUID().toString();
    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final DynamicConfigService configService;
    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;
    @Autowired(required = false)
    private JsonMapper jsonMapper;

    public DmSseHub(DynamicConfigService configService) {
        this.configService = configService;
    }

    public SseEmitter subscribe(Long userId) {
        if (!configService.getBoolean("dm.sse.enabled", true)) {
            SseEmitter disabled = new SseEmitter(0L);
            disabled.complete();
            return disabled;
        }
        SseEmitter emitter = new SseEmitter(300_000L);
        emitters.computeIfAbsent(userId, k -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable cleanup = () -> removeEmitter(userId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());
        try {
            emitter.send(SseEmitter.event().name("connected").data(Map.of("userId", userId)));
        } catch (IOException e) {
            cleanup.run();
        }
        return emitter;
    }

    public void pushToUser(Long userId, String eventName, Object payload) {
        if (userId == null) {
            return;
        }
        pushLocal(userId, eventName, payload);
        if (redisTemplate != null && jsonMapper != null) {
            try {
                String envelope = jsonMapper.writeValueAsString(Map.of(
                        "origin", instanceId,
                        "userId", userId,
                        "event", eventName,
                        "data", payload
                ));
                redisTemplate.convertAndSend(REDIS_CHANNEL, envelope);
            } catch (Exception e) {
                log.debug("DM Redis Pub/Sub publish skipped: {}", e.getMessage());
            }
        }
    }

    public void onRedisMessage(String rawJson) {
        if (jsonMapper == null || rawJson == null || rawJson.isBlank()) {
            return;
        }
        try {
            JsonNode node = jsonMapper.readTree(rawJson);
            if (instanceId.equals(node.path("origin").asText(""))) {
                return;
            }
            long userId = node.path("userId").asLong(-1L);
            String eventName = node.path("event").asText("dm_message");
            JsonNode data = node.path("data");
            if (userId > 0) {
                pushLocal(userId, eventName, data);
            }
        } catch (Exception e) {
            log.debug("Ignoring malformed DM pub/sub message: {}", e.getMessage());
        }
    }

    private void pushLocal(Long userId, String eventName, Object payload) {
        List<SseEmitter> list = emitters.get(userId);
        if (list == null || list.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name(eventName).data(payload));
            } catch (IOException e) {
                removeEmitter(userId, emitter);
            }
        }
    }

    private void removeEmitter(Long userId, SseEmitter emitter) {
        List<SseEmitter> list = emitters.get(userId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                emitters.remove(userId, list);
            }
        }
    }
}
