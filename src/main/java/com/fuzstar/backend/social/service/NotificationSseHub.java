package com.fuzstar.backend.social.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cluster.ClusterSyncBus;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.social.model.Notification;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lightweight in-process Server-Sent Events (SSE) hub for real-time notification delivery.
 */
@Component
public class NotificationSseHub {
    private static final int MAX_CONNECTIONS_PER_USER = 5;
    private final Map<Long, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final DynamicConfigService configService;
    @Autowired(required = false)
    @Lazy
    private ClusterSyncBus clusterSyncBus;

    public NotificationSseHub(DynamicConfigService configService) {
        this.configService = configService;
    }

    public SseEmitter subscribe(Long userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Authentication required");
        }
        long timeoutMs = Math.min(1_800_000L,
                Math.max(30_000L, configService.getLong("engagement.sse.timeout_ms")));
        SseEmitter emitter = new SseEmitter(timeoutMs);
        CopyOnWriteArrayList<SseEmitter> list = emitters.compute(userId, (k, existing) -> {
            CopyOnWriteArrayList<SseEmitter> target = existing != null ? existing : new CopyOnWriteArrayList<>();
            if (target.size() >= MAX_CONNECTIONS_PER_USER) {
                throw new BusinessException(ErrorCode.RATE_LIMITED, "Too many active notification streams");
            }
            target.add(emitter);
            return target;
        });
        Runnable cleanup = () -> emitters.computeIfPresent(userId, (k, existing) -> {
            existing.remove(emitter);
            return existing.isEmpty() ? null : existing;
        });
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());
        return emitter;
    }

    public void push(Long userId, Notification notification) {
        if (clusterSyncBus != null && clusterSyncBus.publishSseNotification(userId, notification)) {
            return;
        }
        pushLocal(userId, notification);
    }

    public void pushLocal(Long userId, Notification notification) {
        List<SseEmitter> list = emitters.get(userId);
        if (list == null || list.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                SseEmitter.SseEventBuilder event = SseEmitter.event()
                        .name("notification")
                        .data(notification);
                if (notification.getId() != null) {
                    event.id(String.valueOf(notification.getId()));
                }
                emitter.send(event);
            } catch (IOException | IllegalStateException e) {
                emitters.computeIfPresent(userId, (k, existing) -> {
                    existing.remove(emitter);
                    return existing.isEmpty() ? null : existing;
                });
            }
        }
    }

    @Scheduled(fixedDelay = 25_000L)
    public void sendHeartbeats() {
        for (Map.Entry<Long, CopyOnWriteArrayList<SseEmitter>> entry : emitters.entrySet()) {
            Long userId = entry.getKey();
            for (SseEmitter emitter : entry.getValue()) {
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (IOException | IllegalStateException e) {
                    emitters.computeIfPresent(userId, (k, existing) -> {
                        existing.remove(emitter);
                        return existing.isEmpty() ? null : existing;
                    });
                }
            }
        }
    }

    public int activeSubscriberCount(Long userId) {
        List<SseEmitter> list = emitters.get(userId);
        return list == null ? 0 : list.size();
    }
}
