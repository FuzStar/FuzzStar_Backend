package com.fuzstar.backend.common.outbox;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.mq.MessageQueueRouter;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.ops.metrics.FuzzStarMetrics;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Transactional Outbox service providing at-least-once delivery with exponential backoff and DLQ replay.
 */
@Service
public class OutboxService {
    private final DomainEventOutboxMapper outboxMapper;
    private final MessageQueueRouter mqRouter;
    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;
    @Autowired(required = false)
    private FuzzStarMetrics metrics;

    public OutboxService(DomainEventOutboxMapper outboxMapper,
                         MessageQueueRouter mqRouter,
                         DynamicConfigService configService,
                         JsonMapper jsonMapper) {
        this.outboxMapper = outboxMapper;
        this.mqRouter = mqRouter;
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public DomainEventOutbox enqueue(String topic, String eventType, String routingKey, Map<String, Object> payload) {
        String json;
        try {
            json = jsonMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize outbox payload", e);
        }
        OffsetDateTime now = OffsetDateTime.now();
        DomainEventOutbox row = new DomainEventOutbox();
        row.setTopic(topic);
        row.setEventType(eventType);
        row.setRoutingKey(routingKey == null ? "" : routingKey);
        row.setPayloadJson(json);
        row.setStatus("PENDING");
        row.setRetryCount(0);
        row.setNextRetryAt(now);
        row.setLastError("");
        row.setCreatedAt(now);
        outboxMapper.insert(row);
        return row;
    }

    @Scheduled(fixedDelay = 15_000L, initialDelay = 30_000L)
    @SchedulerLock(name = "outboxDispatcherJob", lockAtMostFor = "PT2M")
    public void dispatchPending() {
        if (!isEnabled()) {
            return;
        }
        int maxRetries = getMaxRetries();
        OffsetDateTime now = OffsetDateTime.now();
        List<DomainEventOutbox> pending = outboxMapper.selectList(new LambdaQueryWrapper<DomainEventOutbox>()
                .eq(DomainEventOutbox::getStatus, "PENDING")
                .le(DomainEventOutbox::getNextRetryAt, now)
                .orderByAsc(DomainEventOutbox::getId)
                .last("LIMIT 50"));
        for (DomainEventOutbox row : pending) {
            try {
                mqRouter.publish(row.getTopic(), row.getRoutingKey(), row.getPayloadJson());
                row.setStatus("SENT");
                row.setSentAt(OffsetDateTime.now());
                row.setLastError("");
                outboxMapper.updateById(row);
                if (metrics != null) metrics.incrementOutboxSent();
            } catch (Exception e) {
                int nextRetry = (row.getRetryCount() == null ? 0 : row.getRetryCount()) + 1;
                row.setRetryCount(nextRetry);
                String err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                row.setLastError(err.length() > 480 ? err.substring(0, 480) : err);
                if (nextRetry >= maxRetries) {
                    row.setStatus("DEAD");
                    if (metrics != null) metrics.incrementOutboxDead();
                } else {
                    long backoffSeconds = (long) (10 * Math.pow(4, Math.min(4, nextRetry - 1)));
                    row.setNextRetryAt(OffsetDateTime.now().plusSeconds(backoffSeconds));
                }
                outboxMapper.updateById(row);
            }
        }
    }

    public List<DomainEventOutbox> listDeadLetters(int limit) {
        int safe = Math.max(1, Math.min(200, limit));
        return outboxMapper.selectList(new LambdaQueryWrapper<DomainEventOutbox>()
                .eq(DomainEventOutbox::getStatus, "DEAD")
                .orderByDesc(DomainEventOutbox::getCreatedAt)
                .last("LIMIT " + safe));
    }

    @Transactional
    public DomainEventOutbox retryDeadLetter(Long id) {
        DomainEventOutbox row = outboxMapper.selectById(id);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Outbox record not found");
        }
        if (!"DEAD".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Only DEAD records can be replayed");
        }
        row.setStatus("PENDING");
        row.setRetryCount(0);
        row.setNextRetryAt(OffsetDateTime.now());
        row.setLastError("");
        outboxMapper.updateById(row);
        return row;
    }

    private boolean isEnabled() {
        try {
            return configService.getBoolean("outbox.dispatcher.enabled");
        } catch (Exception e) {
            return true;
        }
    }

    private int getMaxRetries() {
        try {
            return Math.max(1, configService.getInt("outbox.dispatcher.max_retries"));
        } catch (Exception e) {
            return 5;
        }
    }
}
