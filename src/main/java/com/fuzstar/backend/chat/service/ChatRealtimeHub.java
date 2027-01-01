package com.fuzstar.backend.chat.service;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import jakarta.websocket.Session;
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
public class ChatRealtimeHub {

    public static final String REDIS_CHANNEL = "fs:chat:broadcast";
    private static final Logger log = LoggerFactory.getLogger(ChatRealtimeHub.class);

    private final String instanceId = UUID.randomUUID().toString();
    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<SseEmitter>> sseByRoom = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<Session>> wsByRoom = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<Session>> wsByUser = new ConcurrentHashMap<>();
    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;
    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;

    public ChatRealtimeHub(DynamicConfigService configService, JsonMapper jsonMapper) {
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    public String transportMode() {
        return configService.getString("chat.transport.mode", "BOTH").trim().toUpperCase();
    }

    public boolean supportsSse() {
        String m = transportMode();
        return "BOTH".equals(m) || "SSE".equals(m);
    }

    public boolean supportsWs() {
        String m = transportMode();
        return "BOTH".equals(m) || "WS".equals(m);
    }

    public boolean isAllowedOrigin(String origin) {
        if (origin == null || origin.isBlank()) {
            return true;
        }
        try {
            List<String> allowed = configService.getCsvList("auth.cors.allowed_origins");
            if (allowed.isEmpty()) {
                return false;
            }
            String norm = origin.trim();
            return allowed.stream().anyMatch(a -> a.equalsIgnoreCase(norm));
        } catch (Exception e) {
            return false;
        }
    }

    public SseEmitter subscribeSse(Long roomId, Long userId) {
        if (!supportsSse()) {
            SseEmitter closed = new SseEmitter(0L);
            closed.complete();
            return closed;
        }
        SseEmitter emitter = new SseEmitter(300_000L);
        sseByRoom.computeIfAbsent(roomId, k -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable cleanup = () -> removeSse(roomId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());
        try {
            emitter.send(SseEmitter.event().name("connected").data(Map.of("roomId", roomId, "userId", userId)));
        } catch (IOException e) {
            cleanup.run();
        }
        return emitter;
    }

    public boolean tryRegisterWs(Long roomId, Long userId, Session session) {
        int maxPerUser = Math.max(1, configService.getInt("chat.ws.max_sessions_per_user", 5));
        CopyOnWriteArrayList<Session> userSessions = wsByUser.computeIfAbsent(userId, k -> new CopyOnWriteArrayList<>());
        userSessions.removeIf(s -> !s.isOpen());
        if (userSessions.size() >= maxPerUser) {
            return false;
        }
        session.getUserProperties().put("boundUserId", userId);
        userSessions.add(session);
        wsByRoom.computeIfAbsent(roomId, k -> new CopyOnWriteArrayList<>()).add(session);
        return true;
    }

    public void unregisterWs(Long roomId, Session session) {
        List<Session> list = wsByRoom.get(roomId);
        if (list != null) {
            list.remove(session);
            if (list.isEmpty()) {
                wsByRoom.remove(roomId, list);
            }
        }
        Object uidObj = session.getUserProperties().get("boundUserId");
        if (uidObj instanceof Long uid) {
            List<Session> userList = wsByUser.get(uid);
            if (userList != null) {
                userList.remove(session);
                if (userList.isEmpty()) {
                    wsByUser.remove(uid, userList);
                }
            }
        }
    }

    public void broadcast(Long roomId, String eventName, Object payload) {
        dispatchLocal(roomId, eventName, payload);
        if (redisTemplate != null) {
            try {
                String envelope = jsonMapper.writeValueAsString(Map.of(
                        "origin", instanceId,
                        "roomId", roomId,
                        "event", eventName,
                        "data", payload
                ));
                redisTemplate.convertAndSend(REDIS_CHANNEL, envelope);
            } catch (Exception e) {
                log.debug("Chat Redis Pub/Sub publish skipped: {}", e.getMessage());
            }
        }
    }

    public void onRedisMessage(String rawJson) {
        try {
            JsonNode node = jsonMapper.readTree(rawJson);
            if (instanceId.equals(node.path("origin").asText(""))) {
                return;
            }
            long roomId = node.path("roomId").asLong(-1L);
            String eventName = node.path("event").asText("message");
            JsonNode data = node.path("data");
            if (roomId > 0) {
                dispatchLocal(roomId, eventName, data);
            }
        } catch (Exception e) {
            log.debug("Ignoring malformed chat pub/sub message: {}", e.getMessage());
        }
    }

    private void dispatchLocal(Long roomId, String eventName, Object payload) {
        if (supportsSse()) {
            List<SseEmitter> sseList = sseByRoom.get(roomId);
            if (sseList != null) {
                for (SseEmitter emitter : sseList) {
                    try {
                        emitter.send(SseEmitter.event().name(eventName).data(payload));
                    } catch (IOException e) {
                        removeSse(roomId, emitter);
                    }
                }
            }
        }
        if (supportsWs()) {
            List<Session> wsList = wsByRoom.get(roomId);
            if (wsList != null && !wsList.isEmpty()) {
                String json;
                try {
                    json = jsonMapper.writeValueAsString(Map.of("event", eventName, "data", payload));
                } catch (Exception e) {
                    return;
                }
                for (Session session : wsList) {
                    if (session.isOpen()) {
                        session.getAsyncRemote().sendText(json);
                    } else {
                        unregisterWs(roomId, session);
                    }
                }
            }
        }
    }

    private void removeSse(Long roomId, SseEmitter emitter) {
        List<SseEmitter> list = sseByRoom.get(roomId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                sseByRoom.remove(roomId, list);
            }
        }
    }
}
