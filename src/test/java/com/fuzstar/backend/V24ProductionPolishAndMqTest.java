package com.fuzstar.backend;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.CounterBufferService;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.mq.KafkaMessageQueueGateway;
import com.fuzstar.backend.common.mq.LocalOutboxMessageQueueGateway;
import com.fuzstar.backend.common.mq.MessageQueueRouter;
import com.fuzstar.backend.common.mq.RabbitMqMessageQueueGateway;
import com.fuzstar.backend.common.mq.RedisStreamMessageQueueGateway;
import com.fuzstar.backend.common.mq.RocketMqMessageQueueGateway;
import com.fuzstar.backend.common.outbox.DomainEventOutbox;
import com.fuzstar.backend.common.outbox.DomainEventOutboxMapper;
import com.fuzstar.backend.common.outbox.OutboxService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.configcenter.SystemConfig;
import com.fuzstar.backend.configcenter.mapper.SystemConfigMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.moderation.controller.ModerationController;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.moderation.mapper.SensitiveWordMapper;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.ops.metrics.FuzzStarMetrics;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.mapper.NotificationMapper;
import com.fuzstar.backend.social.model.Notification;
import com.fuzstar.backend.social.service.NotificationService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class V24ProductionPolishAndMqTest {

    @Test
    void notificationAggregationShouldMergeBurstLikesInWindow() {
        NotificationMapper mapper = mock(NotificationMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("notification.aggregate.enabled")).thenReturn(true);
        when(cfg.getInt("notification.aggregate.window_minutes")).thenReturn(60);

        Notification existing = new Notification();
        existing.setId(1L);
        existing.setUserId(10L);
        existing.setGroupKey("LIKE:ARTWORK:99");
        existing.setAggregateCount(1);
        existing.setIsRead(false);
        existing.setUpdatedAt(OffsetDateTime.now());
        when(mapper.selectOne(any())).thenReturn(existing);

        NotificationService svc = new NotificationService(mapper, JsonMapper.builder().build());
        ReflectionTestUtils.setField(svc, "configService", cfg);

        svc.notifyUser(10L, 2L, "LIKE", "ARTWORK", 99L, Map.of("from", "bob"));
        assertThat(existing.getAggregateCount()).isEqualTo(2);
        assertThat(existing.getActorId()).isEqualTo(2L);
        verify(mapper).updateById(existing);
        verify(mapper, never()).insert(any(Notification.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void dynamicConfigRolloutFlagsShouldSupportAllowlistAndPercentage() {
        SystemConfigMapper mapper = mock(SystemConfigMapper.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        org.springframework.data.redis.core.ValueOperations<String, String> ops = mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        DynamicConfigService svc = new DynamicConfigService(mapper, redis, mock(AuditLogService.class));

        SystemConfig allow = new SystemConfig();
        allow.setConfigKey("feature.beta");
        allow.setConfigValue("ALLOWLIST:1,5,9");
        when(mapper.selectById("feature.beta")).thenReturn(allow);
        assertThat(svc.isFeatureEnabledForUser("feature.beta", 5L)).isTrue();
        assertThat(svc.isFeatureEnabledForUser("feature.beta", 6L)).isFalse();

        SystemConfig pct100 = new SystemConfig();
        pct100.setConfigKey("feature.p100");
        pct100.setConfigValue("ROLLOUT:100");
        when(mapper.selectById("feature.p100")).thenReturn(pct100);
        assertThat(svc.isFeatureEnabledForUser("feature.p100", 123L)).isTrue();

        SystemConfig pct0 = new SystemConfig();
        pct0.setConfigKey("feature.p0");
        pct0.setConfigValue("ROLLOUT:0");
        when(mapper.selectById("feature.p0")).thenReturn(pct0);
        assertThat(svc.isFeatureEnabledForUser("feature.p0", 123L)).isFalse();
    }

    @Test
    void moderationClaimLockShouldRejectSecondModerator() {
        ModerationTaskMapper taskMapper = mock(ModerationTaskMapper.class);
        ModerationTask task = new ModerationTask();
        task.setId(7L);
        task.setStatus("PENDING");
        when(taskMapper.selectById(7L)).thenReturn(task);
        when(taskMapper.update(eq(null), any())).thenReturn(0);

        com.fuzstar.backend.moderation.service.ModerationService service =
                new com.fuzstar.backend.moderation.service.ModerationService(
                        mock(ReportMapper.class), taskMapper, mock(SensitiveWordMapper.class),
                        mock(SensitiveWordSafetyAdapter.class), mock(AuditLogService.class),
                        mock(ArtworkMapper.class), mock(CommentMapper.class),
                        mock(com.fuzstar.backend.media.mapper.MediaAssetMapper.class),
                        mock(NotificationService.class));
        ModerationController controller = new ModerationController(service);

        AuthPrincipal mod2 = new AuthPrincipal(2L, "mod2", "MODERATOR", 1, "jti");
        assertThatThrownBy(() -> controller.claimTask(7L, mod2))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    @SuppressWarnings("unchecked")
    void mqRouterShouldSupportRedisStreamAndFallbackUnconfiguredProviders() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        StreamOperations<String, Object, Object> streamOps = mock(StreamOperations.class);
        when(redis.opsForStream()).thenReturn(streamOps);
        when(streamOps.add(any())).thenReturn(RecordId.of("1-0"));
        when(cfg.getString("mq.topic.prefix")).thenReturn("fuzzstar.");
        when(cfg.getLong("mq.redis_stream.maxlen")).thenReturn(1000L);

        LocalOutboxMessageQueueGateway local = new LocalOutboxMessageQueueGateway(mock(ApplicationEventPublisher.class), JsonMapper.builder().build());
        RedisStreamMessageQueueGateway redisGw = new RedisStreamMessageQueueGateway(cfg);
        ReflectionTestUtils.setField(redisGw, "redis", redis);
        KafkaMessageQueueGateway kafka = new KafkaMessageQueueGateway(cfg);
        RabbitMqMessageQueueGateway rabbit = new RabbitMqMessageQueueGateway(cfg);
        RocketMqMessageQueueGateway rocket = new RocketMqMessageQueueGateway(cfg);

        MessageQueueRouter router = new MessageQueueRouter(cfg, List.of(local, redisGw, kafka, rabbit, rocket));

        // Unconfigured KAFKA falls back safely to LOCAL_OUTBOX
        when(cfg.getString("mq.provider")).thenReturn("KAFKA");
        when(cfg.getString("mq.kafka.bootstrap_servers")).thenReturn("");
        assertThat(router.activeGateway().providerName()).isEqualTo("LOCAL_OUTBOX");

        // REDIS_STREAM publishes cleanly
        when(cfg.getString("mq.provider")).thenReturn("REDIS_STREAM");
        router.publish("events", "ARTWORK_PUBLISHED", "{\"id\":1}");
        verify(streamOps).add(any());
        assertThat(router.listProviders().get("activeProvider")).isEqualTo("REDIS_STREAM");
    }

    @Test
    void outboxShouldSendMoveToDeadLetterAndAllowReplay() {
        DomainEventOutboxMapper mapper = mock(DomainEventOutboxMapper.class);
        MessageQueueRouter router = mock(MessageQueueRouter.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("outbox.dispatcher.enabled")).thenReturn(true);
        when(cfg.getInt("outbox.dispatcher.max_retries")).thenReturn(2);

        FuzzStarMetrics metrics = new FuzzStarMetrics(new SimpleMeterRegistry());
        OutboxService svc = new OutboxService(mapper, router, cfg, JsonMapper.builder().build());
        ReflectionTestUtils.setField(svc, "metrics", metrics);

        DomainEventOutbox row = new DomainEventOutbox();
        row.setId(1L); row.setTopic("events"); row.setEventType("TEST");
        row.setRoutingKey("TEST"); row.setPayloadJson("{}");
        row.setStatus("PENDING"); row.setRetryCount(1); row.setNextRetryAt(OffsetDateTime.now().minusSeconds(1));
        when(mapper.selectList(any())).thenReturn(List.of(row));
        doThrow(new RuntimeException("broker down")).when(router).publish(anyString(), anyString(), anyString());

        svc.dispatchPending();
        assertThat(row.getStatus()).isEqualTo("DEAD");
        assertThat(row.getRetryCount()).isEqualTo(2);

        when(mapper.selectById(1L)).thenReturn(row);
        var replayed = svc.retryDeadLetter(1L);
        assertThat(replayed.getStatus()).isEqualTo("PENDING");
        assertThat(replayed.getRetryCount()).isEqualTo(0);
    }

    @Test
    @SuppressWarnings("unchecked")
    void counterBufferShouldAccumulateAndFlushToPostgres() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        when(cfg.getBoolean("performance.counter_buffer.enabled")).thenReturn(true);
        when(redis.opsForHash()).thenReturn(hashOps);
        when(hashOps.entries(CounterBufferService.LIKE_BUFFER_KEY)).thenReturn(Map.of("42", "5"));
        when(hashOps.increment(CounterBufferService.LIKE_BUFFER_KEY, "42", -5L)).thenReturn(0L);

        CounterBufferService svc = new CounterBufferService(cfg);
        ReflectionTestUtils.setField(svc, "redis", redis);
        ReflectionTestUtils.setField(svc, "jdbcTemplate", jdbc);

        assertThat(svc.bufferArtworkLikeDelta(42L, 1L)).isTrue();
        verify(hashOps).increment(CounterBufferService.LIKE_BUFFER_KEY, "42", 1L);

        svc.flushArtworkLikes();
        verify(jdbc).update(contains("UPDATE artworks SET like_count"), eq(5L), eq(42L));
        verify(hashOps).delete(CounterBufferService.LIKE_BUFFER_KEY, "42");
    }
}
