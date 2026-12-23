package com.fuzstar.backend.identity.sms;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * SMSBao (短信宝) adapter driven by system_configs.
 */
@Component
public class SmsBaoGateway implements SmsVerificationGateway {
    private static final Logger log = LoggerFactory.getLogger(SmsBaoGateway.class);

    private final DynamicConfigService configService;
    private final PiiProtectionService pii;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public SmsBaoGateway(DynamicConfigService configService, PiiProtectionService pii) {
        this.configService = configService;
        this.pii = pii;
    }

    @Override
    public String providerName() {
        return "SMSBAO";
    }

    @Override
    public boolean isConfigured() {
        return notBlank("sms.smsbao.username") && notBlank("sms.smsbao.api_key");
    }

    @Override
    public void sendCode(String phoneNumber, String otpCode) {
        if (!isConfigured()) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "SMSBao credentials are not configured");
        }
        String tpl = configService.getString("sms.smsbao.content_template");
        if (tpl == null || tpl.isBlank()) {
            tpl = "【星绒社区】您的验证码是{{code}}，5分钟内有效。";
        }
        String content = tpl.replace("{{code}}", otpCode.trim());
        if (configService.getBoolean("sms.dry_run.enabled")) {
            log.info("[DRY-RUN] SMSBAO send to={} contentLength={}",
                    PiiProtectionService.maskPhone(phoneNumber), content.length());
            return;
        }
        String endpoint = AliyunSmsGateway.requireHttps(configService.getString("sms.smsbao.endpoint"));
        String user = configService.getString("sms.smsbao.username").trim();
        String apiKey = pii.decrypt(configService.getString("sms.smsbao.api_key").trim());

        String url = endpoint + "?u=" + enc(user)
                + "&p=" + enc(apiKey)
                + "&m=" + enc(phoneNumber.trim())
                + "&c=" + enc(content);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String code = resp.body() == null ? "" : resp.body().trim();
            if (resp.statusCode() < 200 || resp.statusCode() >= 300 || !"0".equals(code)) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, describeError(code));
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "SMSBao request error: " + e.getMessage());
        }
    }

    public static String describeError(String statusCode) {
        return switch (statusCode == null ? "" : statusCode.trim()) {
            case "30" -> "SMSBao error 30: Invalid password/API key";
            case "40" -> "SMSBao error 40: Account does not exist";
            case "41" -> "SMSBao error 41: Insufficient balance";
            case "43" -> "SMSBao error 43: IP address restricted";
            case "50" -> "SMSBao error 50: Content contains sensitive words";
            case "51" -> "SMSBao error 51: Invalid phone number";
            default -> "SMSBao send failed (status=" + statusCode + ")";
        };
    }

    private static String enc(String v) {
        return URLEncoder.encode(v, StandardCharsets.UTF_8);
    }

    private boolean notBlank(String key) {
        String v = configService.getString(key);
        return v != null && !v.isBlank();
    }
}
