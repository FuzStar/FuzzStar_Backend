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
        validateSafeUrl(rawUrl, false);
    }

    private static void validateSafeUrl(String rawUrl, boolean requireResolvable) {
        if (rawUrl == null || rawUrl.isBlank() || rawUrl.trim().length() > 2048) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid webhook URL");
        }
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
        if (uri.getUserInfo() != null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Webhook URL must not contain credentials");
        }
        if (uri.getPort() != -1 && (uri.getPort() < 1 || uri.getPort() > 65535)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid webhook port");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Webhook URL missing host");
        }
        String lower = host.toLowerCase();
        if (lower.equals("localhost") || lower.endsWith(".local") || lower.endsWith(".internal")
                || lower.endsWith(".localhost")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Disallowed webhook target host");
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            for (InetAddress addr : addresses) {
                if (isBlockedAddress(addr)) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Private/loopback webhook targets are blocked");
                }
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            if (requireResolvable) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Webhook target host could not be resolved");
            }
            // Unresolvable host at registration time will be re-validated on delivery.
        }
    }

    private static boolean isBlockedAddress(InetAddress addr) {
        if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress() || addr.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = addr.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            int third = bytes[2] & 0xFF;
            if (first == 0 || first == 10 || first == 127 || first >= 224) return true;
            if (first == 100 && second >= 64 && second <= 127) return true; // 100.64.0.0/10 CGNAT
            if (first == 169 && second == 254) return true;
            if (first == 172 && second >= 16 && second <= 31) return true;
            if (first == 192 && second == 168) return true;
            if (first == 192 && second == 0 && (third == 0 || third == 2)) return true;
            if (first == 198 && (second == 18 || second == 19)) return true;
            if (first == 198 && second == 51 && third == 100) return true;
            if (first == 203 && second == 0 && third == 113) return true;
            return false;
        }
        if (bytes.length == 16) {
            int first = bytes[0] & 0xFF;
            if ((first & 0xFE) == 0xFC) return true; // fc00::/7 unique local
            if (first == 0xFE && (bytes[1] & 0xC0) == 0x80) return true; // fe80::/10 link local
            if (first == 0xFE && (bytes[1] & 0xC0) == 0xC0) return true; // fec0::/10 site local
            if (first == 0xFF) return true; // multicast
            // IPv4-mapped ::ffff:a.b.c.d
            boolean mapped = true;
            for (int i = 0; i < 10; i++) if (bytes[i] != 0) mapped = false;
            if (mapped && bytes[10] == (byte) 0xFF && bytes[11] == (byte) 0xFF) {
                byte[] v4 = new byte[]{bytes[12], bytes[13], bytes[14], bytes[15]};
                try {
                    return isBlockedAddress(InetAddress.getByAddress(v4));
                } catch (Exception ignored) {
                    return true;
                }
            }
            // Block IPv6 transition prefixes that can embed private/loopback IPv4 addresses.
            if (first == 0x00 && (bytes[1] & 0xFF) == 0x64
                    && (bytes[2] & 0xFF) == 0xFF && (bytes[3] & 0xFF) == 0x9B) {
                return true; // 64:ff9b::/96 NAT64
            }
            if (first == 0x20 && (bytes[1] & 0xFF) == 0x02) {
                return true; // 2002::/16 6to4
            }
            if (first == 0x20 && (bytes[1] & 0xFF) == 0x01 && bytes[2] == 0 && bytes[3] == 0) {
                return true; // 2001::/32 Teredo
            }
            return false;
        }
        return true;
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
                validateSafeUrl(h.getTargetUrl(), true);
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
