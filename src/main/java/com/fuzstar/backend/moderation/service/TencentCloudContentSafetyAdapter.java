package com.fuzstar.backend.moderation.service;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.tencent.Tc3Signer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tencent Cloud Content Moderation SPI (TMS text + IMS image), reusing shared Tc3Signer.
 * Degrades gracefully to PASS when credentials are not configured so local/CI dev stays unblocked.
 */
@Component
public class TencentCloudContentSafetyAdapter implements ImageSafetyGateway {

    private static final Logger log = LoggerFactory.getLogger(TencentCloudContentSafetyAdapter.class);

    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public TencentCloudContentSafetyAdapter(DynamicConfigService configService, JsonMapper jsonMapper) {
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public String providerName() {
        return "TENCENT_TMS_IMS";
    }

    public boolean isConfigured() {
        return !envOrConfig("TENCENT_CLOUD_SECRET_ID", "moderation.tencent.secret_id").isBlank()
                && !envOrConfig("TENCENT_CLOUD_SECRET_KEY", "moderation.tencent.secret_key").isBlank();
    }

    @Override
    public ContentSafetyGateway.SafetyCheckResult checkImage(byte[] imageBytes, String mimeType) {
        if (imageBytes == null || imageBytes.length == 0) {
            return ContentSafetyGateway.SafetyCheckResult.pass();
        }
        if (!isConfigured()) {
            return ContentSafetyGateway.SafetyCheckResult.pass();
        }
        try {
            String endpoint = configService.getString("moderation.tencent.ims_endpoint", "https://ims.tencentcloudapi.com");
            String region = configService.getString("moderation.tencent.region", "ap-guangzhou");
            String bizType = configService.getString("moderation.tencent.biz_type", "");
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("FileContent", Base64.getEncoder().encodeToString(imageBytes));
            if (!bizType.isBlank()) {
                body.put("BizType", bizType);
            }
            JsonNode resp = postSigned(endpoint, "ims", "ImageModeration", "2020-12-29", region, body);
            return mapSuggestion(resp.path("Suggestion").asText("Pass"), resp.path("Label").asText(""));
        } catch (Exception e) {
            log.warn("Tencent Cloud IMS check failed (degraded to REVIEW): {}", e.getMessage());
            return ContentSafetyGateway.SafetyCheckResult.review("tencent_ims_unavailable");
        }
    }

    public ContentSafetyGateway.SafetyCheckResult checkText(String text) {
        if (text == null || text.isBlank()) {
            return ContentSafetyGateway.SafetyCheckResult.pass();
        }
        if (!isConfigured()) {
            return ContentSafetyGateway.SafetyCheckResult.pass();
        }
        try {
            String endpoint = configService.getString("moderation.tencent.tms_endpoint", "https://tms.tencentcloudapi.com");
            String region = configService.getString("moderation.tencent.region", "ap-guangzhou");
            String bizType = configService.getString("moderation.tencent.biz_type", "");
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("Content", Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)));
            if (!bizType.isBlank()) {
                body.put("BizType", bizType);
            }
            JsonNode resp = postSigned(endpoint, "tms", "TextModeration", "2020-12-29", region, body);
            return mapSuggestion(resp.path("Suggestion").asText("Pass"), resp.path("Label").asText(""));
        } catch (Exception e) {
            log.warn("Tencent Cloud TMS check failed (degraded to REVIEW): {}", e.getMessage());
            return ContentSafetyGateway.SafetyCheckResult.review("tencent_tms_unavailable");
        }
    }

    static ContentSafetyGateway.SafetyCheckResult mapSuggestion(String suggestion, String label) {
        String s = suggestion == null ? "Pass" : suggestion.trim();
        String reason = (label == null || label.isBlank()) ? "tencent_" + s.toLowerCase() : "tencent_" + label.toLowerCase();
        if ("Block".equalsIgnoreCase(s)) {
            return ContentSafetyGateway.SafetyCheckResult.block(reason);
        }
        if ("Review".equalsIgnoreCase(s)) {
            return ContentSafetyGateway.SafetyCheckResult.review(reason);
        }
        return ContentSafetyGateway.SafetyCheckResult.pass();
    }

    private JsonNode postSigned(String endpoint, String service, String action, String version,
                                String region, Map<String, Object> body) throws Exception {
        String secretId = envOrConfig("TENCENT_CLOUD_SECRET_ID", "moderation.tencent.secret_id");
        String secretKey = envOrConfig("TENCENT_CLOUD_SECRET_KEY", "moderation.tencent.secret_key");
        int timeoutMs = Math.max(500, configService.getInt("moderation.tencent.timeout_ms", 3000));
        String host = URI.create(endpoint).getHost();
        String payload = jsonMapper.writeValueAsString(body);
        Map<String, String> headers = Tc3Signer.sign(
                secretId, secretKey, service, host, action, version, region, payload, Instant.now());
        HttpRequest.Builder req = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofMillis(timeoutMs))
                .POST(HttpRequest.BodyPublishers.ofString(payload));
        headers.forEach(req::header);
        HttpResponse<String> resp = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString());
        JsonNode root = jsonMapper.readTree(resp.body()).path("Response");
        if (root.has("Error")) {
            throw new IllegalStateException(root.path("Error").path("Message").asText("Tencent moderation API error"));
        }
        return root;
    }

    private String envOrConfig(String envKey, String cfgKey) {
        String env = System.getenv(envKey);
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        String cfg = configService.getString(cfgKey, "");
        return cfg == null ? "" : cfg.trim();
    }
}
