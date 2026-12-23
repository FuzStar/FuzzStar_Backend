package com.fuzstar.backend.identity.sms;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Aliyun Phone Number Verification Service (DYPNS / 短信认证) adapter.
 * Supports SendSmsVerifyCode and reserves CheckSmsVerifyCode verification hook.
 */
@Component
public class AliyunDypnsGateway implements SmsVerificationGateway {
    private static final Logger log = LoggerFactory.getLogger(AliyunDypnsGateway.class);

    private final DynamicConfigService configService;
    private final PiiProtectionService pii;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public AliyunDypnsGateway(DynamicConfigService configService, PiiProtectionService pii) {
        this.configService = configService;
        this.pii = pii;
    }

    @Override
    public String providerName() {
        return "ALIYUN_DYPNS";
    }

    @Override
    public boolean isConfigured() {
        return notBlank("sms.aliyun_dypns.access_key_id")
                && notBlank("sms.aliyun_dypns.access_key_secret")
                && notBlank("sms.aliyun_dypns.sign_name")
                && notBlank("sms.aliyun_dypns.template_code");
    }

    @Override
    public boolean supportsExternalVerify() {
        return true;
    }

    @Override
    public void sendCode(String phoneNumber, String otpCode) {
        if (!isConfigured()) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Aliyun DYPNS credentials/template are not configured");
        }
        if (configService.getBoolean("sms.dry_run.enabled")) {
            log.info("[DRY-RUN] ALIYUN_DYPNS SendSmsVerifyCode to={} scheme={}",
                    PiiProtectionService.maskPhone(phoneNumber), configService.getString("sms.aliyun_dypns.scheme_name"));
            return;
        }
        String endpoint = AliyunSmsGateway.requireHttps(configService.getString("sms.aliyun_dypns.endpoint"));
        String akId = configService.getString("sms.aliyun_dypns.access_key_id").trim();
        String akSecret = pii.decrypt(configService.getString("sms.aliyun_dypns.access_key_secret").trim());
        int validSec = Math.max(60, configService.getInt("sms.aliyun_dypns.valid_time_seconds"));
        int codeLen = Math.max(4, Math.min(8, configService.getInt("sms.aliyun_dypns.code_length")));

        TreeMap<String, String> params = new TreeMap<>();
        params.put("AccessKeyId", akId);
        params.put("Action", "SendSmsVerifyCode");
        params.put("CodeLength", String.valueOf(codeLen));
        params.put("Format", "JSON");
        params.put("PhoneNumber", phoneNumber.trim());
        params.put("SchemeName", configService.getString("sms.aliyun_dypns.scheme_name").trim());
        params.put("SignName", configService.getString("sms.aliyun_dypns.sign_name").trim());
        params.put("SignatureMethod", "HMAC-SHA1");
        params.put("SignatureNonce", UUID.randomUUID().toString());
        params.put("SignatureVersion", "1.0");
        params.put("TemplateCode", configService.getString("sms.aliyun_dypns.template_code").trim());
        params.put("TemplateParam", "{\"code\":\"" + otpCode.trim() + "\",\"min\":\"" + ((validSec + 59) / 60) + "\"}");
        params.put("Timestamp", Instant.now().toString());
        params.put("ValidTime", String.valueOf(validSec));
        params.put("Version", "2017-05-25");

        String query = AliyunSmsGateway.buildSignedQuery(params, akSecret);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint + "/?" + query))
                    .timeout(Duration.ofSeconds(8))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300 || !resp.body().contains("\"Code\":\"OK\"")) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Aliyun DYPNS send failed (HTTP " + resp.statusCode() + ")");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Aliyun DYPNS request error: " + e.getMessage());
        }
    }

    public boolean checkVerifyCode(String phoneNumber, String otpCode) {
        if (!isConfigured()) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Aliyun DYPNS is not configured");
        }
        if (configService.getBoolean("sms.dry_run.enabled")) {
            log.info("[DRY-RUN] ALIYUN_DYPNS CheckSmsVerifyCode to={}", PiiProtectionService.maskPhone(phoneNumber));
            return otpCode != null && otpCode.matches("^\\d{4,8}$");
        }
        String endpoint = AliyunSmsGateway.requireHttps(configService.getString("sms.aliyun_dypns.endpoint"));
        String akId = configService.getString("sms.aliyun_dypns.access_key_id").trim();
        String akSecret = pii.decrypt(configService.getString("sms.aliyun_dypns.access_key_secret").trim());

        TreeMap<String, String> params = new TreeMap<>();
        params.put("AccessKeyId", akId);
        params.put("Action", "CheckSmsVerifyCode");
        params.put("Format", "JSON");
        params.put("PhoneNumber", phoneNumber.trim());
        params.put("SchemeName", configService.getString("sms.aliyun_dypns.scheme_name").trim());
        params.put("SignatureMethod", "HMAC-SHA1");
        params.put("SignatureNonce", UUID.randomUUID().toString());
        params.put("SignatureVersion", "1.0");
        params.put("Timestamp", Instant.now().toString());
        params.put("VerifyCode", otpCode == null ? "" : otpCode.trim());
        params.put("Version", "2017-05-25");

        String query = AliyunSmsGateway.buildSignedQuery(params, akSecret);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint + "/?" + query))
                    .timeout(Duration.ofSeconds(8))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return resp.statusCode() >= 200 && resp.statusCode() < 300 && resp.body().contains("\"VerifyResult\":\"PASS\"");
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Aliyun DYPNS verify error: " + e.getMessage());
        }
    }

    private boolean notBlank(String key) {
        String v = configService.getString(key);
        return v != null && !v.isBlank();
    }
}
