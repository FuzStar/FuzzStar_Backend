package com.fuzstar.backend.chat.ws;

import com.fuzstar.backend.chat.service.ChatRealtimeHub;
import jakarta.websocket.OnClose;
import jakarta.websocket.OnError;
import jakarta.websocket.OnMessage;
import jakarta.websocket.OnOpen;
import jakarta.websocket.Session;
import jakarta.websocket.server.PathParam;
import jakarta.websocket.server.ServerEndpoint;

@ServerEndpoint("/ws/chat/rooms/{roomId}")
public class ChatWebSocketEndpoint {

    private static volatile ChatRealtimeHub realtimeHub;

    public static void setRealtimeHub(ChatRealtimeHub hub) {
        realtimeHub = hub;
    }

    @OnOpen
    public void onOpen(Session session, @PathParam("roomId") Long roomId) {
        ChatRealtimeHub hub = realtimeHub;
        if (hub == null || !hub.supportsWs()) {
            try {
                session.close();
            } catch (Exception ignored) {}
            return;
        }
        hub.registerWs(roomId, session);
        session.getAsyncRemote().sendText("{\"event\":\"connected\",\"roomId\":" + roomId + "}");
    }

    @OnMessage
    public void onMessage(Session session, String message) {
        if ("ping".equalsIgnoreCase(message == null ? "" : message.trim())) {
            session.getAsyncRemote().sendText("{\"event\":\"pong\"}");
        }
    }

    @OnClose
    public void onClose(Session session, @PathParam("roomId") Long roomId) {
        ChatRealtimeHub hub = realtimeHub;
        if (hub != null) {
            hub.unregisterWs(roomId, session);
        }
    }

    @OnError
    public void onError(Session session, Throwable error, @PathParam("roomId") Long roomId) {
        ChatRealtimeHub hub = realtimeHub;
        if (hub != null) {
            hub.unregisterWs(roomId, session);
        }
    }
}
