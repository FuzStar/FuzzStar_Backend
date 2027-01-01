package com.fuzstar.backend.chat.ws;

import com.fuzstar.backend.chat.service.ChatRealtimeHub;
import jakarta.websocket.server.ServerContainer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ChatWebSocketConfig {

    private static final Logger log = LoggerFactory.getLogger(ChatWebSocketConfig.class);

    @Bean
    public ServletContextInitializer chatWebSocketRegistrar(ChatRealtimeHub realtimeHub) {
        ChatWebSocketEndpoint.setRealtimeHub(realtimeHub);
        return servletContext -> {
            Object container = servletContext.getAttribute(ServerContainer.class.getName());
            if (container instanceof ServerContainer serverContainer) {
                try {
                    serverContainer.addEndpoint(ChatWebSocketEndpoint.class);
                    log.info("Registered Jakarta WebSocket endpoint /ws/chat/rooms/{{roomId}}");
                } catch (Exception e) {
                    log.warn("Could not register chat WebSocket endpoint: {}", e.getMessage());
                }
            }
        };
    }
}
