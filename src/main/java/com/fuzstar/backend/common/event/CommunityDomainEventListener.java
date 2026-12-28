package com.fuzstar.backend.common.event;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.developer.mapper.DeveloperAppMapper;
import com.fuzstar.backend.developer.model.DeveloperApp;
import com.fuzstar.backend.developer.service.DeveloperWebhookService;
import com.fuzstar.backend.ops.service.OpsWebhookService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Asynchronous domain event dispatcher using Java 21 virtual threads.
 * Routes security alerts to OpsWebhookService and community events to active DeveloperApps.
 */
@Component
public class CommunityDomainEventListener {
    private static final Logger log = LoggerFactory.getLogger(CommunityDomainEventListener.class);

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    @Autowired(required = false)
    private OpsWebhookService opsWebhookService;
    @Autowired(required = false)
    private DeveloperAppMapper developerAppMapper;
    @Autowired(required = false)
    private DeveloperWebhookService developerWebhookService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onDomainEvent(CommunityDomainEvent event) {
        if (event == null || event.eventType() == null || event.eventType().isBlank()) {
            return;
        }
        executor.submit(() -> dispatch(event));
    }

    private void dispatch(CommunityDomainEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventType", event.eventType());
        body.put("actorUserId", event.actorUserId());
        body.put("targetType", event.targetType());
        body.put("targetId", event.targetId());
        if (event.payload() != null) {
            body.putAll(event.payload());
        }
        if ("SECURITY_ALERT".equalsIgnoreCase(event.eventType()) && opsWebhookService != null) {
            try {
                opsWebhookService.dispatch(event.eventType(), body);
            } catch (Exception e) {
                log.warn("Ops webhook dispatch failed for {}: {}", event.eventType(), e.getMessage());
            }
        }
        if (developerAppMapper != null && developerWebhookService != null) {
            try {
                List<DeveloperApp> apps = developerAppMapper.selectList(new LambdaQueryWrapper<DeveloperApp>()
                        .eq(DeveloperApp::getStatus, "ACTIVE")
                        .ne(DeveloperApp::getWebhookUrl, "")
                        .last("LIMIT 50"));
                for (DeveloperApp app : apps) {
                    if (app.getWebhookUrl() != null && !app.getWebhookUrl().isBlank()) {
                        try {
                            developerWebhookService.dispatchToApp(app, event.eventType(), body);
                        } catch (Exception e) {
                            log.warn("Developer webhook dispatch failed appId={}: {}", app.getId(), e.getMessage());
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("Failed to list developer apps for domain event {}: {}", event.eventType(), e.getMessage());
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.close();
    }
}
