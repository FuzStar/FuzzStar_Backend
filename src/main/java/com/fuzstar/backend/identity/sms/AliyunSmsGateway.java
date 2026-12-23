package com.fuzstar.backend.identity.sms;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Aliyun SMS (Dysmsapi SendSms) adapter driven by system_configs.
 * Honors sms.dry_run.enabled by default until real credentials are configured.
 */
@Component
public class AliyunSmsGateway implements SmsVerificationGateway {
    private static final Logger log = LoggerFactory.getLogger(AliyunSmsGateway.class);

    private final DynamicConfigService configService;
    private final PiiProtectionService pii;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public AliyunSmsGateway(DynamicConfigService configService, PiiProtectionService pii) {
        this.configService = configService;
        this.pii = pii;
    }

    @Override
    public String providerName() {
        return "ALIYUN_SMS";
    }

    @Override
    public boolean isConfigured() {
        return notBlank("sms.aliyun.access_key_id")
                && notBlank("sms.aliyun.access_key_secret")
                && notBlank("sms.aliyun.sign_name")
                && notBlank("sms.aliyun.template_code");
    }

    @Override
    public void sendCode(String phoneNumber, String otpCode) {
        if (!isConfigured()) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Aliyun SMS credentials/template are not configured");
        }
        if (configService.getBoolean("sms.dry_run.enabled")) {
            log.info("[DRY-RUN] ALIYUN_SMS SendSms to={} template={}",
                    PiiProtectionService.maskPhone(phoneNumber), configService.getString("sms.aliyun.template_code"));
            return;
        }
        String endpoint = requireHttps(configService.getString("sms.aliyun.endpoint"));
        String akId = configService.getString("sms.aliyun.access_key_id").trim();
        String akSecret = pii.decrypt(configService.getString("sms.aliyun.access_key_secret").trim());
        String signName = configService.getString("sms.aliyun.sign_name").trim();
        String templateCode = configService.getString("sms.aliyun.template_code").trim();
        String paramKey = configService.getString("sms.aliyun.template_param_key");
        if (paramKey == null || paramKey.isBlank()) paramKey = "code";

        TreeMap<String, String> params = new TreeMap<>();
        params.put("AccessKeyId", akId);
        params.put("Action", "SendSms");
        params.put("Format", "JSON");
        params.put("PhoneNumbers", phoneNumber.trim());
        params.put("SignName", signName);
        params.put("SignatureMethod", "HMAC-SHA1");
        params.put("SignatureNonce", UUID.randomUUID().toString());
        params.put("SignatureVersion", "1.0");
        params.put("TemplateCode", templateCode);
        params.put("TemplateParam", "{\"" + paramKey.trim() + "\":\"" + otpCode.trim() + "\"}");
        params.put("Timestamp", Instant.now().toString());
        params.put("Version", "2017-05-25");

        String query = buildSignedQuery(params, akSecret);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint + "/?" + query))
                    .timeout(Duration.ofSeconds(8))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300 || !resp.body().contains("\"Code\":\"OK\"")) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Aliyun SMS send failed (HTTP " + resp.statusCode() + ")");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Aliyun SMS request error: " + e.getMessage());
        }
    }

    static String buildSignedQuery(TreeMap<String, String> sortedParams, String accessKeySecret) {
        StringBuilder canonical = new StringBuilder();
        for (Map.Entry<String, String> e : sortedParams.entrySet()) {
            if (!canonical.isEmpty()) canonical.append('&');
            canonical.append(percentEncode(e.getKey())).append('=').append(percentEncode(e.getValue()));
        }
        String stringToSign = "GET&%2F&" + percentEncode(canonical.toString());
        String sig = hmacSha1Base64(accessKeySecret + "&", stringToSign);
        return "Signature=" + percentEncode(sig) + "&" + canonical;
    }

    static String hmacSha1Base64(String key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return Base64.getEncoder().encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA1 signing failed", e);
        }
    }

    static String percentEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
                .replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
    }

    static String requireHttps(String url) {
        if (url == null || !url.trim().toLowerCase(Locale.ROOT).startsWith("https://")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "SMS endpoint must use HTTPS");
        }
        String trimmed = url.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private boolean notBlank(String key) {
        String v = configService.getString(key);
        return v != null && !v.isBlank();
    }
}
