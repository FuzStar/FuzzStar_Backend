package com.fuzstar.backend.security.qr;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cluster.ClusterSyncBus;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lightweight Server-Sent Events (SSE) hub for QR code login status push.
 * Broadcasts across instances via ClusterSyncBus when Redis Pub/Sub is enabled.
 */
@Component
public class QrSseHub {
    private static final int MAX_CONNECTIONS_PER_QR = 3;
    private static final Set<String> TERMINAL_STATUSES = Set.of("CONFIRMED", "CANCELLED", "EXPIRED", "CONSUMED");

    private final Map<String, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final DynamicConfigService configService;
    @Autowired(required = false)
    @Lazy
    private ClusterSyncBus clusterSyncBus;

    public QrSseHub(DynamicConfigService configService) {
        this.configService = configService;
    }

    public SseEmitter subscribe(String qrId, Map<String, Object> initialPayload) {
        long timeoutMs = Math.min(300_000L,
                Math.max(15_000L, configService.getLong("auth.qr.sse_timeout_ms")));
        SseEmitter emitter = new SseEmitter(timeoutMs);
        emitters.compute(qrId, (k, existing) -> {
            CopyOnWriteArrayList<SseEmitter> list = existing != null ? existing : new CopyOnWriteArrayList<>();
            if (list.size() >= MAX_CONNECTIONS_PER_QR) {
                throw new BusinessException(ErrorCode.RATE_LIMITED, "Too many active QR status streams");
            }
            list.add(emitter);
            return list;
        });
        Runnable cleanup = () -> emitters.computeIfPresent(qrId, (k, existing) -> {
            existing.remove(emitter);
            return existing.isEmpty() ? null : existing;
        });
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());

        if (initialPayload != null) {
            sendEvent(qrId, emitter, initialPayload);
        }
        return emitter;
    }

    public void push(String qrId, Map<String, Object> payload) {
        if (clusterSyncBus != null && clusterSyncBus.publishQrStatus(qrId, payload)) {
            return;
        }
        pushLocal(qrId, payload);
    }

    public void pushLocal(String qrId, Map<String, Object> payload) {
        List<SseEmitter> list = emitters.get(qrId);
        if (list == null || list.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : list) {
            sendEvent(qrId, emitter, payload);
        }
    }

    private void sendEvent(String qrId, SseEmitter emitter, Map<String, Object> payload) {
        try {
            String status = payload.get("status") == null ? "" : String.valueOf(payload.get("status"));
            emitter.send(SseEmitter.event().name("qr-status").data(payload));
            if (TERMINAL_STATUSES.contains(status)) {
                emitter.complete();
                removeEmitter(qrId, emitter);
            }
        } catch (IOException | IllegalStateException e) {
            removeEmitter(qrId, emitter);
        }
    }

    private void removeEmitter(String qrId, SseEmitter emitter) {
        emitters.computeIfPresent(qrId, (k, existing) -> {
            existing.remove(emitter);
            return existing.isEmpty() ? null : existing;
        });
    }

    @Scheduled(fixedDelay = 25_000L)
    public void sendHeartbeats() {
        for (Map.Entry<String, CopyOnWriteArrayList<SseEmitter>> entry : emitters.entrySet()) {
            String qrId = entry.getKey();
            for (SseEmitter emitter : entry.getValue()) {
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (IOException | IllegalStateException e) {
                    removeEmitter(qrId, emitter);
                }
            }
        }
    }
}
