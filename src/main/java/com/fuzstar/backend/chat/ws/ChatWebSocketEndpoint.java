package com.fuzstar.backend.chat.ws;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.chat.mapper.ChatRoomMemberMapper;
import com.fuzstar.backend.chat.model.ChatRoomMember;
import com.fuzstar.backend.chat.service.ChatRealtimeHub;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.auth.JwtTokenService;
import jakarta.websocket.CloseReason;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.HandshakeResponse;
import jakarta.websocket.OnClose;
import jakarta.websocket.OnError;
import jakarta.websocket.OnMessage;
import jakarta.websocket.OnOpen;
import jakarta.websocket.Session;
import jakarta.websocket.server.HandshakeRequest;
import jakarta.websocket.server.PathParam;
import jakarta.websocket.server.ServerEndpoint;
import jakarta.websocket.server.ServerEndpointConfig;

import java.util.List;
import java.util.Map;

@ServerEndpoint(value = "/ws/chat/rooms/{roomId}", configurator = ChatWebSocketEndpoint.AuthConfigurator.class)
public class ChatWebSocketEndpoint {

    private static final String ATTR_USER_ID = "authenticatedUserId";

    private static volatile ChatRealtimeHub realtimeHub;
    private static volatile JwtTokenService jwtTokenService;
    private static volatile ChatRoomMemberMapper memberMapper;

    public static void configure(ChatRealtimeHub hub, JwtTokenService jwt, ChatRoomMemberMapper members) {
        realtimeHub = hub;
        jwtTokenService = jwt;
        memberMapper = members;
    }

    public static class AuthConfigurator extends ServerEndpointConfig.Configurator {
        @Override
        public void modifyHandshake(ServerEndpointConfig sec, HandshakeRequest request, HandshakeResponse response) {
            String token = extractToken(request);
            JwtTokenService jwt = jwtTokenService;
            if (token != null && !token.isBlank() && jwt != null) {
                try {
                    AuthPrincipal principal = jwt.verifyAccessToken(token);
                    if (principal != null) {
                        sec.getUserProperties().put(ATTR_USER_ID, principal.userId());
                    }
                } catch (Exception ignored) {
                    // Unauthenticated; rejected in @OnOpen
                }
            }
        }

        private String extractToken(HandshakeRequest request) {
            Map<String, List<String>> params = request.getParameterMap();
            if (params != null && params.containsKey("token") && !params.get("token").isEmpty()) {
                return params.get("token").get(0);
            }
            Map<String, List<String>> headers = request.getHeaders();
            if (headers != null) {
                for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                    if ("authorization".equalsIgnoreCase(e.getKey()) && !e.getValue().isEmpty()) {
                        String val = e.getValue().get(0);
                        if (val != null && val.regionMatches(true, 0, "Bearer ", 0, 7)) {
                            return val.substring(7).trim();
                        }
                    }
                }
            }
            return null;
        }
    }

    @OnOpen
    public void onOpen(Session session, EndpointConfig config, @PathParam("roomId") Long roomId) {
        ChatRealtimeHub hub = realtimeHub;
        ChatRoomMemberMapper members = memberMapper;
        Object uidObj = config.getUserProperties().get(ATTR_USER_ID);
        if (hub == null || !hub.supportsWs() || !(uidObj instanceof Long userId)) {
            closeQuietly(session, CloseReason.CloseCodes.VIOLATED_POLICY, "Authentication required");
            return;
        }
        if (members != null) {
            Long cnt = members.selectCount(new LambdaQueryWrapper<ChatRoomMember>()
                    .eq(ChatRoomMember::getRoomId, roomId)
                    .eq(ChatRoomMember::getUserId, userId));
            if (cnt == null || cnt == 0L) {
                closeQuietly(session, CloseReason.CloseCodes.VIOLATED_POLICY, "Not a room member");
                return;
            }
        }
        hub.registerWs(roomId, session);
        session.getAsyncRemote().sendText("{\"event\":\"connected\",\"roomId\":" + roomId + ",\"userId\":" + userId + "}");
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

    private static void closeQuietly(Session session, CloseReason.CloseCode code, String reason) {
        try {
            session.close(new CloseReason(code, reason));
        } catch (Exception ignored) {}
    }
}
