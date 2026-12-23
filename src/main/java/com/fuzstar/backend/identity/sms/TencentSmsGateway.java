package com.fuzstar.backend.identity.sms;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Tencent Cloud SMS (腾讯云短信) adapter using TC3-HMAC-SHA256 signing.
 */
@Component
public class TencentSmsGateway implements SmsVerificationGateway {
    private static final Logger log = LoggerFactory.getLogger(TencentSmsGateway.class);

    private final DynamicConfigService configService;
    private final PiiProtectionService pii;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public TencentSmsGateway(DynamicConfigService configService,
                             PiiProtectionService pii,
                             JsonMapper jsonMapper) {
        this.configService = configService;
        this.pii = pii;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public String providerName() {
        return "TENCENT_SMS";
    }

    @Override
    public boolean isConfigured() {
        return notBlank("sms.tencent.secret_id")
                && notBlank("sms.tencent.secret_key")
                && notBlank("sms.tencent.sdk_app_id")
                && notBlank("sms.tencent.sign_name")
                && notBlank("sms.tencent.template_id");
    }

    @Override
    public void sendCode(String phoneNumber, String otpCode) {
        if (!isConfigured()) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Tencent Cloud SMS credentials/template are not configured");
        }
        if (configService.getBoolean("sms.dry_run.enabled")) {
            log.info("[DRY-RUN] TENCENT_SMS SendSms to={} templateId={}",
                    PiiProtectionService.maskPhone(phoneNumber), configService.getString("sms.tencent.template_id"));
            return;
        }
        String endpoint = AliyunSmsGateway.requireHttps(configService.getString("sms.tencent.endpoint"));
        String host = URI.create(endpoint).getHost();
        String region = configService.getString("sms.tencent.region");
        if (region == null || region.isBlank()) region = "ap-guangzhou";
        String secretId = configService.getString("sms.tencent.secret_id").trim();
        String secretKey = pii.decrypt(configService.getString("sms.tencent.secret_key").trim());

        String payload;
        try {
            payload = jsonMapper.writeValueAsString(Map.of(
                    "PhoneNumberSet", List.of(phoneNumber.trim()),
                    "SmsSdkAppId", configService.getString("sms.tencent.sdk_app_id").trim(),
                    "SignName", configService.getString("sms.tencent.sign_name").trim(),
                    "TemplateId", configService.getString("sms.tencent.template_id").trim(),
                    "TemplateParamSet", List.of(otpCode.trim())
            ));
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Failed to serialize Tencent SMS payload");
        }

        long timestamp = Instant.now().getEpochSecond();
        String authorization = signTc3(secretId, secretKey, host, payload, timestamp);

        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(8))
                    .header("Authorization", authorization)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Host", host)
                    .header("X-TC-Action", "SendSms")
                    .header("X-TC-Timestamp", String.valueOf(timestamp))
                    .header("X-TC-Version", "2021-01-11")
                    .header("X-TC-Region", region.trim())
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300 || resp.body().contains("\"Error\"")) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Tencent SMS send failed (HTTP " + resp.statusCode() + ")");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Tencent SMS request error: " + e.getMessage());
        }
    }

    public static String signTc3(String secretId, String secretKey, String host, String payload, long timestamp) {
        try {
            String date = LocalDate.ofInstant(Instant.ofEpochSecond(timestamp), ZoneOffset.UTC).toString();
            String service = "sms";
            String canonicalHeaders = "content-type:application/json; charset=utf-8\nhost:" + host + "\nx-tc-action:sendsms\n";
            String signedHeaders = "content-type;host;x-tc-action";
            String hashedPayload = sha256Hex(payload);
            String canonicalRequest = "POST\n/\n\n" + canonicalHeaders + "\n" + signedHeaders + "\n" + hashedPayload;
            String credentialScope = date + "/" + service + "/tc3_request";
            String stringToSign = "TC3-HMAC-SHA256\n" + timestamp + "\n" + credentialScope + "\n" + sha256Hex(canonicalRequest);

            byte[] secretDate = hmacSha256(("TC3" + secretKey).getBytes(StandardCharsets.UTF_8), date);
            byte[] secretService = hmacSha256(secretDate, service);
            byte[] secretSigning = hmacSha256(secretService, "tc3_request");
            String signature = HexFormat.of().formatHex(hmacSha256(secretSigning, stringToSign));

            return "TC3-HMAC-SHA256 Credential=" + secretId + "/" + credentialScope
                    + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature;
        } catch (Exception e) {
            throw new IllegalStateException("TC3-HMAC-SHA256 signing failed", e);
        }
    }

    private static byte[] hmacSha256(byte[] key, String msg) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(msg.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(String input) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
    }

    private boolean notBlank(String key) {
        String v = configService.getString(key);
        return v != null && !v.isBlank();
    }
}
