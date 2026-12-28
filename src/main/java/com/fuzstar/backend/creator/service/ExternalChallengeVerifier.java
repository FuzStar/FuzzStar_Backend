package com.fuzstar.backend.creator.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.growth.mapper.CreatorVerificationMapper;
import com.fuzstar.backend.growth.model.CreatorVerification;
import com.fuzstar.backend.ops.service.OpsWebhookService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * SSRF-safe external profile challenge code verifier.
 * Disabled by default via verification.auto_verify.enabled.
 */
@Service
public class ExternalChallengeVerifier {
    private static final int MAX_BODY_BYTES = 128 * 1024;

    private final DynamicConfigService configService;
    @Autowired(required = false)
    private CreatorVerificationMapper verificationMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public ExternalChallengeVerifier(DynamicConfigService configService) {
        this.configService = configService;
    }

    public Map<String, Object> autoVerifyForUser(Long userId, Long verificationId) {
        if (verificationMapper == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Verification repository unavailable");
        }
        CreatorVerification ticket = verificationMapper.selectById(verificationId);
        if (ticket == null || !userId.equals(ticket.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Verification ticket not found");
        }
        boolean matched = verifyCodeOnProfile(ticket.getExternalProfileUrl(), ticket.getChallengeCode());
        return Map.of("verificationId", verificationId, "matched", matched);
    }

    public boolean verifyCodeOnProfile(String profileUrl, String expectedCode) {
        if (!configService.getBoolean("verification.auto_verify.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Automated verification is currently disabled");
        }
        if (expectedCode == null || expectedCode.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "expectedCode is required");
        }
        OpsWebhookService.validateSafeUrl(profileUrl, true);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(profileUrl.trim()))
                    .timeout(Duration.ofSeconds(4))
                    .header("User-Agent", "FuzzStar-Verifier/1.0")
                    .GET()
                    .build();
            HttpResponse<InputStream> res = httpClient.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                return false;
            }
            try (InputStream is = res.body()) {
                byte[] buf = is.readNBytes(MAX_BODY_BYTES);
                String body = new String(buf, StandardCharsets.UTF_8);
                return body.contains(expectedCode.trim());
            }
        } catch (Exception e) {
            return false;
        }
    }
}
