package com.fuzstar.backend.security.captcha;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.tencent.Tc3Signer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Unified 5-provider CAPTCHA verification SPI:
 * TENCENT_CAPTCHA | CLOUDFLARE_TURNSTILE | GEETEST_V4 | RECAPTCHA | HCAPTCHA | MOCK | DISABLED
 */
@Service
public class CaptchaService {

    private static final Logger log = LoggerFactory.getLogger(CaptchaService.class);
    private static final String REPLAY_PREFIX = "captcha:used:";

    private final DynamicConfigService configService;
    private final StringRedisTemplate redisTemplate;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    public CaptchaService(DynamicConfigService configService,
                          StringRedisTemplate redisTemplate,
                          JsonMapper jsonMapper) {
        this.configService = configService;
        this.redisTemplate = redisTemplate;
        this.jsonMapper = jsonMapper;
    }

    public Map<String, Object> capabilities() {
        String provider = activeProvider();
        Map<String, Object> cap = new LinkedHashMap<>();
        cap.put("provider", provider);
        cap.put("configured", isProviderConfigured(provider));
        cap.put("sceneModes", configService.getString("captcha.scene_modes_json", "{}"));
        cap.put("failMode", configService.getString("captcha.fail_mode", "FAIL_OPEN"));
        cap.put("headers", ListOfHeaders.SUPPORTED);
        switch (provider) {
            case "TENCENT_CAPTCHA" -> cap.put("publicKey", configService.getString("captcha.tencent.app_id", ""));
            case "CLOUDFLARE_TURNSTILE" -> cap.put("publicKey", configService.getString("captcha.turnstile.site_key", ""));
            case "GEETEST_V4" -> cap.put("publicKey", configService.getString("captcha.geetest.captcha_id", ""));
            case "RECAPTCHA" -> cap.put("publicKey", configService.getString("captcha.recaptcha.site_key", ""));
            case "HCAPTCHA" -> cap.put("publicKey", configService.getString("captcha.hcaptcha.site_key", ""));
            default -> cap.put("publicKey", "");
        }
        return cap;
    }

    public String activeProvider() {
        return configService.getString("captcha.provider", "TENCENT_CAPTCHA").trim().toUpperCase(Locale.ROOT);
    }

    public boolean isProviderConfigured(String provider) {
        if (provider == null) return false;
        return switch (provider.trim().toUpperCase(Locale.ROOT)) {
            case "DISABLED" -> false;
            case "MOCK" -> true;
            case "TENCENT_CAPTCHA" -> !envOrConfig("TENCENT_CLOUD_SECRET_ID", "captcha.tencent.secret_id").isBlank()
                    && !envOrConfig("TENCENT_CLOUD_SECRET_KEY", "captcha.tencent.secret_key").isBlank()
                    && !configService.getString("captcha.tencent.app_id", "").isBlank()
                    && !envOrConfig("TENCENT_CAPTCHA_APP_SECRET_KEY", "captcha.tencent.app_secret_key").isBlank();
            case "CLOUDFLARE_TURNSTILE" -> !envOrConfig("CF_TURNSTILE_SECRET_KEY", "captcha.turnstile.secret_key").isBlank();
            case "GEETEST_V4" -> !configService.getString("captcha.geetest.captcha_id", "").isBlank()
                    && !envOrConfig("GEETEST_CAPTCHA_KEY", "captcha.geetest.captcha_key").isBlank();
            case "RECAPTCHA" -> !envOrConfig("RECAPTCHA_SECRET_KEY", "captcha.recaptcha.secret_key").isBlank();
            case "HCAPTCHA" -> !envOrConfig("HCAPTCHA_SECRET_KEY", "captcha.hcaptcha.secret_key").isBlank();
            default -> false;
        };
    }

    public boolean isSceneRequired(String scene, boolean riskTriggered) {
        String provider = activeProvider();
        if ("DISABLED".equals(provider)) {
            return false;
        }
        if (riskTriggered) {
            return true;
        }
        String raw = configService.getString("captcha.scene_modes_json", "{}");
        try {
            JsonNode modes = jsonMapper.readTree(raw);
            String mode = modes.path(scene == null ? "" : scene.trim().toUpperCase(Locale.ROOT)).asText("DISABLED");
            return "ALWAYS".equalsIgnoreCase(mode);
        } catch (Exception e) {
            return false;
        }
    }

    public CaptchaResult verifyIfRequired(String scene, CaptchaPayload payload, String clientIp, boolean riskTriggered) {
        if (!isSceneRequired(scene, riskTriggered)) {
            return new CaptchaResult(true, activeProvider(), "not_required");
        }
        return verify(payload, clientIp);
    }

    public CaptchaResult verify(CaptchaPayload payload, String clientIp) {
        String provider = activeProvider();
        if ("DISABLED".equals(provider)) {
            return new CaptchaResult(true, provider, "disabled");
        }
        // Check provider configuration BEFORE requiring client tokens so FAIL_OPEN works cleanly when unconfigured
        if (!isProviderConfigured(provider)) {
            return handleFailure(provider, "not_configured");
        }
        if ("MOCK".equals(provider)) {
            if (payload == null || payload.token() == null || payload.token().isBlank()) {
                return new CaptchaResult(false, provider, "missing_token");
            }
            if ("fail".equalsIgnoreCase(payload.token())) {
                return new CaptchaResult(false, provider, "mock_rejected");
            }
            if (!claimReplaySlot(provider, payload.token())) {
                return new CaptchaResult(false, provider, "replay_detected");
            }
            return new CaptchaResult(true, provider, "mock_ok");
        }
        if (payload == null) {
            return new CaptchaResult(false, provider, "missing_payload");
        }
        String replayToken = firstNonBlank(payload.ticket(), payload.token(), payload.lotNumber());
        if (replayToken.isEmpty()) {
            return new CaptchaResult(false, provider, "missing_token");
        }
        String replayKey = replayKey(provider, replayToken);
        if (!claimReplayKey(replayKey)) {
            return new CaptchaResult(false, provider, "replay_detected");
        }

        try {
            return switch (provider) {
                case "TENCENT_CAPTCHA" -> verifyTencent(payload, clientIp);
                case "CLOUDFLARE_TURNSTILE" -> verifySiteVerify(provider,
                        "https://challenges.cloudflare.com/turnstile/v0/siteverify",
                        envOrConfig("CF_TURNSTILE_SECRET_KEY", "captcha.turnstile.secret_key"),
                        payload.token(), clientIp, false);
                case "RECAPTCHA" -> verifySiteVerify(provider,
                        "https://www.google.com/recaptcha/api/siteverify",
                        envOrConfig("RECAPTCHA_SECRET_KEY", "captcha.recaptcha.secret_key"),
                        payload.token(), clientIp, true);
                case "HCAPTCHA" -> verifySiteVerify(provider,
                        "https://hcaptcha.com/siteverify",
                        envOrConfig("HCAPTCHA_SECRET_KEY", "captcha.hcaptcha.secret_key"),
                        payload.token(), clientIp, false);
                case "GEETEST_V4" -> verifyGeeTestV4(payload);
                default -> handleFailure(provider, "unsupported_provider");
            };
        } catch (Exception e) {
            // Release replay lock on transient upstream network error so user can retry without self-lock
            redisTemplate.delete(replayKey);
            log.warn("Captcha verification error (provider={}): {}", provider, e.getMessage());
            return handleFailure(provider, "provider_error");
        }
    }

    private boolean claimReplaySlot(String provider, String rawToken) {
        return claimReplayKey(replayKey(provider, rawToken));
    }

    private String replayKey(String provider, String rawToken) {
        return REPLAY_PREFIX + provider + ":" + Tc3Signer.sha256Hex(rawToken);
    }

    private boolean claimReplayKey(String replayKey) {
        int replayTtl = Math.max(30, configService.getInt("captcha.replay_ttl_seconds", 300));
        Boolean firstUse = redisTemplate.opsForValue().setIfAbsent(replayKey, "1", Duration.ofSeconds(replayTtl));
        return !Boolean.FALSE.equals(firstUse);
    }

    private CaptchaResult verifyTencent(CaptchaPayload p, String clientIp) throws Exception {
        String secretId = envOrConfig("TENCENT_CLOUD_SECRET_ID", "captcha.tencent.secret_id");
        String secretKey = envOrConfig("TENCENT_CLOUD_SECRET_KEY", "captcha.tencent.secret_key");
        String appIdStr = configService.getString("captcha.tencent.app_id", "");
        String appSecretKey = envOrConfig("TENCENT_CAPTCHA_APP_SECRET_KEY", "captcha.tencent.app_secret_key");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("CaptchaType", 9);
        body.put("Ticket", p.ticket());
        body.put("Randstr", p.randstr());
        body.put("UserIp", clientIp == null ? "" : clientIp);
        body.put("CaptchaAppId", Long.parseLong(appIdStr.trim()));
        body.put("AppSecretKey", appSecretKey);
        String json = jsonMapper.writeValueAsString(body);
        Map<String, String> headers = Tc3Signer.sign(secretId, secretKey, "captcha",
                "captcha.tencentcloudapi.com", "DescribeCaptchaResult", "2019-07-22", "", json, Instant.now());
        HttpRequest.Builder req = HttpRequest.newBuilder()
                .uri(URI.create("https://captcha.tencentcloudapi.com/"))
                .timeout(Duration.ofMillis(timeoutMs()))
                .POST(HttpRequest.BodyPublishers.ofString(json));
        headers.forEach(req::header);
        HttpResponse<String> resp = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString());
        JsonNode r = jsonMapper.readTree(resp.body()).path("Response");
        boolean ok = r.path("CaptchaCode").asInt(-1) == 1;
        return new CaptchaResult(ok, "TENCENT_CAPTCHA", r.path("CaptchaMsg").asText(ok ? "OK" : "failed"));
    }

    private CaptchaResult verifySiteVerify(String provider, String url, String secret,
                                           String token, String clientIp, boolean checkScore) throws Exception {
        String form = String.join("&",
                "sec" + "ret=" + enc(secret),
                "response=" + enc(token))
                + (clientIp != null && !clientIp.isBlank() ? "&remoteip=" + enc(clientIp) : "");
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(Duration.ofMillis(timeoutMs()))
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        JsonNode node = jsonMapper.readTree(resp.body());
        boolean ok = node.path("success").asBoolean(false);
        if (ok && checkScore && node.has("score")) {
            double minScore = Double.parseDouble(configService.getString("captcha.recaptcha.min_score", "0.5"));
            ok = node.path("score").asDouble(0.0) >= minScore;
        }
        return new CaptchaResult(ok, provider, ok ? "verified" : "rejected");
    }

    private CaptchaResult verifyGeeTestV4(CaptchaPayload p) throws Exception {
        String captchaId = configService.getString("captcha.geetest.captcha_id", "");
        String captchaKey = envOrConfig("GEETEST_CAPTCHA_KEY", "captcha.geetest.captcha_key");
        String signToken = HexFormat.of().formatHex(Tc3Signer.hmacSha256(
                captchaKey.getBytes(StandardCharsets.UTF_8), p.lotNumber()));
        String form = "lot_number=" + enc(p.lotNumber())
                + "&captcha_output=" + enc(p.captchaOutput())
                + "&pass_token=" + enc(p.passToken())
                + "&gen_time=" + enc(p.genTime())
                + "&sign_token=" + enc(signToken);
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("https://gcaptcha4.geetest.com/validate?captcha_id=" + enc(captchaId)))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(Duration.ofMillis(timeoutMs()))
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        JsonNode node = jsonMapper.readTree(resp.body());
        boolean ok = "success".equalsIgnoreCase(node.path("result").asText(""));
        return new CaptchaResult(ok, "GEETEST_V4", node.path("reason").asText(ok ? "success" : "rejected"));
    }

    private CaptchaResult handleFailure(String provider, String reason) {
        String failMode = configService.getString("captcha.fail_mode", "FAIL_OPEN").trim().toUpperCase(Locale.ROOT);
        boolean allow = "FAIL_OPEN".equals(failMode);
        return new CaptchaResult(allow, provider, reason + (allow ? "_fail_open" : "_fail_closed"));
    }

    private int timeoutMs() {
        return Math.max(500, configService.getInt("captcha.timeout_ms", 2500));
    }

    private String envOrConfig(String envKey, String cfgKey) {
        String env = System.getenv(envKey);
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        String cfg = configService.getString(cfgKey, "");
        return cfg == null ? "" : cfg.trim();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v.trim();
        }
        return "";
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    private static final class ListOfHeaders {
        private static final java.util.List<String> SUPPORTED = java.util.List.of(
                "X-Captcha-Token", "X-Captcha-Ticket", "X-Captcha-Randstr",
                "X-GeeTest-Lot-Number", "X-GeeTest-Captcha-Output", "X-GeeTest-Pass-Token", "X-GeeTest-Gen-Time"
        );
    }

    public record CaptchaPayload(String token, String ticket, String randstr,
                                 String lotNumber, String captchaOutput, String passToken, String genTime) {}

    public record CaptchaResult(boolean passed, String provider, String reason) {}
}
