package com.fuzstar.backend.ops.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.ops.mapper.OpsWebhookMapper;
import com.fuzstar.backend.ops.model.OpsWebhook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

@Service
public class OpsWebhookService {
    private static final Logger log = LoggerFactory.getLogger(OpsWebhookService.class);

    private final OpsWebhookMapper webhookMapper;
    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public OpsWebhookService(OpsWebhookMapper webhookMapper,
                             DynamicConfigService configService,
                             JsonMapper jsonMapper) {
        this.webhookMapper = webhookMapper;
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    public static String signPayload(String secret, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "v1=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign webhook payload", e);
        }
    }

    public static void validateSafeUrl(String rawUrl) {
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid webhook URL");
        }
        String scheme = uri.getScheme();
        if (!"https".equalsIgnoreCase(scheme)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Webhook URL must use HTTPS");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Webhook URL missing host");
        }
        String lower = host.toLowerCase();
        if (lower.equals("localhost") || lower.endsWith(".local") || lower.endsWith(".internal")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Disallowed webhook target host");
        }
        try {
            InetAddress addr = InetAddress.getByName(host);
            if (addr.isAnyLocalAddress() || addr.isLoopbackAddress()
                    || addr.isLinkLocalAddress() || addr.isSiteLocalAddress()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Private/loopback webhook targets are blocked");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception ignored) {
            // Unresolvable host at registration time will fail safely on delivery
        }
    }

    public void dispatch(String eventType, Map<String, Object> payload) {
        if (!configService.getBoolean("ops.webhooks.enabled")) {
            return;
        }
        List<OpsWebhook> hooks = webhookMapper.selectList(new LambdaQueryWrapper<OpsWebhook>()
                .eq(OpsWebhook::getEnabled, true));
        for (OpsWebhook h : hooks) {
            if (h.getEventTypes() != null && !h.getEventTypes().isEmpty()
                    && !h.getEventTypes().contains(eventType) && !h.getEventTypes().contains("*")) {
                continue;
            }
            try {
                // Re-validate DNS/IP right before delivery to mitigate DNS rebinding SSRF
                validateSafeUrl(h.getTargetUrl());
                String body = jsonMapper.writeValueAsString(Map.of(
                        "event", eventType,
                        "timestamp", Instant.now().toString(),
                        "payload", payload == null ? Map.of() : payload
                ));
                HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(h.getTargetUrl()))
                        .timeout(Duration.ofSeconds(5))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
                if (h.getSecretKey() != null && !h.getSecretKey().isBlank()) {
                    req.header("X-FuzzStar-Webhook-Signature", signPayload(h.getSecretKey(), body));
                }
                httpClient.sendAsync(req.build(), HttpResponse.BodyHandlers.discarding());
            } catch (Exception e) {
                log.warn("Ops webhook dispatch failed id={} event={}: {}", h.getId(), eventType, e.getMessage());
            }
        }
    }
}
