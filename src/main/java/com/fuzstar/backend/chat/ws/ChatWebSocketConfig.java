package com.fuzstar.backend.chat.ws;

import com.fuzstar.backend.chat.mapper.ChatRoomMemberMapper;
import com.fuzstar.backend.chat.service.ChatRealtimeHub;
import com.fuzstar.backend.chat.service.GroupChatService;
import com.fuzstar.backend.security.auth.JwtTokenService;
import jakarta.websocket.server.ServerContainer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;

@Configuration
public class ChatWebSocketConfig {

    private static final Logger log = LoggerFactory.getLogger(ChatWebSocketConfig.class);

    @Bean
    public ServletContextInitializer chatWebSocketRegistrar(ChatRealtimeHub realtimeHub,
                                                            GroupChatService groupChatService,
                                                            JwtTokenService jwtTokenService,
                                                            ChatRoomMemberMapper memberMapper) {
        ChatWebSocketEndpoint.configure(realtimeHub, groupChatService, jwtTokenService, memberMapper);
        return servletContext -> {
            Object container = servletContext.getAttribute(ServerContainer.class.getName());
            if (container instanceof ServerContainer serverContainer) {
                try {
                    serverContainer.addEndpoint(ChatWebSocketEndpoint.class);
                    log.info("Registered authenticated Jakarta WebSocket endpoint /ws/chat/rooms/{{roomId}}");
                } catch (Exception e) {
                    log.warn("Could not register chat WebSocket endpoint: {}", e.getMessage());
                }
            }
        };
    }

    @Bean
    @ConditionalOnBean(RedisConnectionFactory.class)
    public RedisMessageListenerContainer chatPubSubListenerContainer(RedisConnectionFactory connectionFactory,
                                                                     ChatRealtimeHub realtimeHub) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(
                (message, pattern) -> realtimeHub.onRedisMessage(new String(message.getBody(), StandardCharsets.UTF_8)),
                new ChannelTopic(ChatRealtimeHub.REDIS_CHANNEL));
        return container;
    }
}
