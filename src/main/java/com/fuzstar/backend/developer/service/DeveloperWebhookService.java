package com.fuzstar.backend.developer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.developer.mapper.DeveloperWebhookDeliveryMapper;
import com.fuzstar.backend.developer.model.DeveloperApp;
import com.fuzstar.backend.developer.model.DeveloperWebhookDelivery;
import com.fuzstar.backend.ops.service.OpsWebhookService;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Outbound HMAC-signed webhook dispatcher for developer OAuth2 apps.
 * Reuses OpsWebhookService SSRF defenses and stores delivery audit rows.
 */
@Service
public class DeveloperWebhookService {
    private final DeveloperWebhookDeliveryMapper deliveryMapper;
    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public DeveloperWebhookService(DeveloperWebhookDeliveryMapper deliveryMapper,
                                   DynamicConfigService configService,
                                   JsonMapper jsonMapper) {
        this.deliveryMapper = deliveryMapper;
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    public DeveloperWebhookDelivery dispatchToApp(DeveloperApp app, String eventType, Map<String, Object> data) {
        if (!configService.getBoolean("developer.webhook.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Developer webhooks are currently disabled");
        }
        if (app.getWebhookUrl() == null || app.getWebhookUrl().isBlank()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Developer app has no webhookUrl configured");
        }
        OpsWebhookService.validateSafeUrl(app.getWebhookUrl(), true);

        String body;
        try {
            body = jsonMapper.writeValueAsString(Map.of(
                    "event", eventType,
                    "timestamp", Instant.now().toString(),
                    "appId", String.valueOf(app.getId()),
                    "data", data == null ? Map.of() : data
            ));
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Failed to serialize webhook payload");
        }

        String secret = app.getWebhookSecret() == null ? "" : app.getWebhookSecret();
        String sig = OpsWebhookService.signPayload(secret, body);
        int maxRetries = Math.max(1, Math.min(5, configService.getInt("developer.webhook.max_retries")));

        Integer lastStatus = null;
        boolean success = false;
        String err = "";
        int attempt = 0;

        for (int i = 1; i <= maxRetries; i++) {
            attempt = i;
            try {
                OpsWebhookService.validateSafeUrl(app.getWebhookUrl(), true);
                HttpRequest req = HttpRequest.newBuilder(URI.create(app.getWebhookUrl().trim()))
                        .timeout(Duration.ofSeconds(4))
                        .header("Content-Type", "application/json")
                        .header("X-FuzzStar-Event", eventType)
                        .header("X-FuzzStar-Signature", sig)
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
                HttpResponse<Void> resp = httpClient.send(req, HttpResponse.BodyHandlers.discarding());
                lastStatus = resp.statusCode();
                if (lastStatus >= 200 && lastStatus < 300) {
                    success = true;
                    err = "";
                    break;
                }
                err = "HTTP " + lastStatus;
            } catch (Exception e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
        }

        OffsetDateTime now = OffsetDateTime.now();
        DeveloperWebhookDelivery row = new DeveloperWebhookDelivery();
        row.setAppId(app.getId());
        row.setEventType(eventType);
        row.setTargetUrl(app.getWebhookUrl().trim());
        row.setPayloadJson(body);
        row.setHttpStatus(lastStatus);
        row.setSuccess(success);
        row.setAttemptCount(attempt);
        row.setErrorMessage(err.length() > 500 ? err.substring(0, 500) : err);
        row.setDeliveredAt(success ? now : null);
        row.setCreatedAt(now);
        deliveryMapper.insert(row);
        return row;
    }

    public List<DeveloperWebhookDelivery> listDeliveries(Long appId) {
        return deliveryMapper.selectList(new LambdaQueryWrapper<DeveloperWebhookDelivery>()
                .eq(DeveloperWebhookDelivery::getAppId, appId)
                .orderByDesc(DeveloperWebhookDelivery::getCreatedAt)
                .last("LIMIT 50"));
    }
}
