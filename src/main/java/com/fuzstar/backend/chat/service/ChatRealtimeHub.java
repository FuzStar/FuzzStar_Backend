package com.fuzstar.backend.chat.service;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import jakarta.websocket.Session;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class ChatRealtimeHub {

    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<SseEmitter>> sseByRoom = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<Session>> wsByRoom = new ConcurrentHashMap<>();
    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;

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

    public void registerWs(Long roomId, Session session) {
        wsByRoom.computeIfAbsent(roomId, k -> new CopyOnWriteArrayList<>()).add(session);
    }

    public void unregisterWs(Long roomId, Session session) {
        List<Session> list = wsByRoom.get(roomId);
        if (list != null) {
            list.remove(session);
            if (list.isEmpty()) {
                wsByRoom.remove(roomId, list);
            }
        }
    }

    public void broadcast(Long roomId, String eventName, Object payload) {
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
