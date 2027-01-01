package com.fuzstar.backend.common.cluster;

import com.fuzstar.backend.dm.enhanced.DmSseHub;
import org.springframework.beans.factory.annotation.Autowired;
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
            ClusterSyncBus syncBus,
            @Autowired(required = false) DmSseHub dmSseHub) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(
                (message, pattern) -> syncBus.onMessage(new String(message.getBody(), StandardCharsets.UTF_8)),
                new ChannelTopic(ClusterSyncBus.CHANNEL));
        if (dmSseHub != null) {
            container.addMessageListener(
                    (message, pattern) -> dmSseHub.onRedisMessage(new String(message.getBody(), StandardCharsets.UTF_8)),
                    new ChannelTopic(DmSseHub.REDIS_CHANNEL));
        }
        return container;
    }
}
