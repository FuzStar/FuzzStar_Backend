package com.fuzstar.backend.chat.ws;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.chat.mapper.ChatRoomMemberMapper;
import com.fuzstar.backend.chat.model.ChatRoomMember;
import com.fuzstar.backend.chat.service.ChatRealtimeHub;
import com.fuzstar.backend.chat.service.GroupChatService;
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
    private static final String ATTR_TICKET = "wsTicket";
    private static final String ATTR_ORIGIN_OK = "originAllowed";

    private static volatile ChatRealtimeHub realtimeHub;
    private static volatile GroupChatService groupChatService;
    private static volatile JwtTokenService jwtTokenService;
    private static volatile ChatRoomMemberMapper memberMapper;

    public static void configure(ChatRealtimeHub hub,
                                 GroupChatService chatService,
                                 JwtTokenService jwt,
                                 ChatRoomMemberMapper members) {
        realtimeHub = hub;
        groupChatService = chatService;
        jwtTokenService = jwt;
        memberMapper = members;
    }

    public static class AuthConfigurator extends ServerEndpointConfig.Configurator {
        @Override
        public void modifyHandshake(ServerEndpointConfig sec, HandshakeRequest request, HandshakeResponse response) {
            ChatRealtimeHub hub = realtimeHub;
            String origin = extractHeader(request, "origin");
            boolean originOk = hub != null && hub.isAllowedOrigin(origin);
            sec.getUserProperties().put(ATTR_ORIGIN_OK, originOk);
            if (!originOk) {
                return;
            }
            // Preferred: one-time 30s ws_ticket (never leaks long-lived JWT into query logs)
            Map<String, List<String>> params = request.getParameterMap();
            if (params != null && params.containsKey("ticket") && !params.get("ticket").isEmpty()) {
                sec.getUserProperties().put(ATTR_TICKET, params.get("ticket").get(0));
                return;
            }
            // Non-browser clients: standard Authorization: Bearer header
            String authHeader = extractHeader(request, "authorization");
            JwtTokenService jwt = jwtTokenService;
            if (authHeader != null && authHeader.regionMatches(true, 0, "Bearer ", 0, 7) && jwt != null) {
                try {
                    AuthPrincipal principal = jwt.verifyAccessToken(authHeader.substring(7).trim());
                    if (principal != null) {
                        sec.getUserProperties().put(ATTR_USER_ID, principal.userId());
                    }
                } catch (Exception ignored) {}
            }
        }

        private String extractHeader(HandshakeRequest request, String name) {
            Map<String, List<String>> headers = request.getHeaders();
            if (headers == null) return null;
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (name.equalsIgnoreCase(e.getKey()) && !e.getValue().isEmpty()) {
                    return e.getValue().get(0);
                }
            }
            return null;
        }
    }

    @OnOpen
    public void onOpen(Session session, EndpointConfig config, @PathParam("roomId") Long roomId) {
        ChatRealtimeHub hub = realtimeHub;
        GroupChatService chatSvc = groupChatService;
        ChatRoomMemberMapper members = memberMapper;
        if (!Boolean.TRUE.equals(config.getUserProperties().get(ATTR_ORIGIN_OK))) {
            closeQuietly(session, CloseReason.CloseCodes.VIOLATED_POLICY, "Origin not allowed");
            return;
        }
        if (hub == null || !hub.supportsWs()) {
            closeQuietly(session, CloseReason.CloseCodes.VIOLATED_POLICY, "WebSocket transport disabled");
            return;
        }
        Long userId = null;
        Object ticketObj = config.getUserProperties().get(ATTR_TICKET);
        if (ticketObj instanceof String ticket && chatSvc != null) {
            userId = chatSvc.consumeWsTicket(ticket, roomId);
        } else if (config.getUserProperties().get(ATTR_USER_ID) instanceof Long uid) {
            userId = uid;
        }
        if (userId == null) {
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
        if (!hub.tryRegisterWs(roomId, userId, session)) {
            closeQuietly(session, CloseReason.CloseCodes.TRY_AGAIN_LATER, "Too many concurrent WebSocket sessions");
            return;
        }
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
