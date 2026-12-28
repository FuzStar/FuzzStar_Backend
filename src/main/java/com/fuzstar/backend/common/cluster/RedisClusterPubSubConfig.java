package com.fuzstar.backend.common.cluster;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;

@Configuration
@ConditionalOnBean(RedisConnectionFactory.class)
public class RedisClusterPubSubConfig {

    @Bean
    public RedisMessageListenerContainer clusterSyncListenerContainer(
            RedisConnectionFactory connectionFactory,
            ClusterSyncBus syncBus) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(
                (message, pattern) -> syncBus.onMessage(new String(message.getBody(), StandardCharsets.UTF_8)),
                new ChannelTopic(ClusterSyncBus.CHANNEL));
        return container;
    }
}
