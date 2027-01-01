package com.fuzstar.backend.compliance.kyc.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.compliance.kyc.mapper.KycVerificationSessionMapper;
import com.fuzstar.backend.compliance.kyc.mapper.UserKycProfileMapper;
import com.fuzstar.backend.compliance.kyc.model.KycVerificationSession;
import com.fuzstar.backend.compliance.kyc.model.UserKycProfile;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.tencent.Tc3Signer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class KycVerificationService {

    private final UserKycProfileMapper profileMapper;
    private final KycVerificationSessionMapper sessionMapper;
    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public KycVerificationService(UserKycProfileMapper profileMapper,
                                  KycVerificationSessionMapper sessionMapper,
                                  DynamicConfigService configService,
                                  JsonMapper jsonMapper) {
        this.profileMapper = profileMapper;
        this.sessionMapper = sessionMapper;
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    public Map<String, Object> capabilities() {
        String provider = configService.getString("kyc.provider", "TENCENT_CLOUD").trim().toUpperCase();
        boolean configured = !"TENCENT_CLOUD".equals(provider) || hasTencentCredentials();
        return Map.of(
                "provider", provider,
                "configured", configured,
                "requiredScenes", configService.getString("kyc.required_scenes", "[]"),
                "validityDays", configService.getInt("kyc.validity_days", 365)
        );
    }

    public UserKycProfile getMyStatus(Long userId) {
        return profileMapper.selectById(userId);
    }

    @Transactional
    public Map<String, Object> createSession(Long userId, String scene, String returnUrl) {
        String provider = configService.getString("kyc.provider", "TENCENT_CLOUD").trim().toUpperCase();
        if ("DISABLED".equals(provider)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "eKYC verification is disabled");
        }
        int ttlMin = Math.max(5, configService.getInt("kyc.session_ttl_minutes", 15));
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime expiresAt = now.plusMinutes(ttlMin);
        String bizToken = "kyc_" + UUID.randomUUID().toString().replace("-", "");
        String ruleId = configService.getString("kyc.tencent.rule_id", "");
        String redirectUrl = "";

        if ("TENCENT_CLOUD".equals(provider)) {
            String secretId = envOrConfig("TENCENT_CLOUD_SECRET_ID", "kyc.tencent.secret_id");
            String secretKey = envOrConfig("TENCENT_CLOUD_SECRET_KEY", "kyc.tencent.secret_key");
            if (secretId.isBlank() || secretKey.isBlank() || ruleId.isBlank()) {
                return Map.of(
                        "provider", provider,
                        "configured", false,
                        "status", "DEGRADED_NOT_CONFIGURED",
                        "message", "Tencent Cloud eKYC credentials or rule_id are not configured"
                );
            }
            String endpoint = configService.getString("kyc.tencent.endpoint", "https://faceid.tencentcloudapi.com");
            String region = configService.getString("kyc.tencent.region", "ap-guangzhou");
            String host = URI.create(endpoint).getHost();
            Map<String, Object> bodyMap = new LinkedHashMap<>();
            bodyMap.put("RuleId", ruleId);
            if (returnUrl != null && !returnUrl.isBlank()) {
                bodyMap.put("RedirectUrl", returnUrl.trim());
            }
            String payload = jsonMapper.writeValueAsString(bodyMap);
            Map<String, String> headers = Tc3Signer.sign(secretId, secretKey, "faceid", host,
                    "DetectAuth", "2018-03-01", region, payload, Instant.now());
            try {
                HttpRequest.Builder req = HttpRequest.newBuilder()
                        .uri(URI.create(endpoint))
                        .timeout(Duration.ofSeconds(5))
                        .POST(HttpRequest.BodyPublishers.ofString(payload));
                headers.forEach(req::header);
                HttpResponse<String> resp = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString());
                JsonNode root = jsonMapper.readTree(resp.body()).path("Response");
                if (root.has("BizToken")) {
                    bizToken = root.path("BizToken").asText();
                    redirectUrl = root.path("Url").asText("");
                } else {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                            "Tencent Cloud DetectAuth error: " + root.path("Error").path("Message").asText("unknown"));
                }
            } catch (BusinessException be) {
                throw be;
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Failed to invoke Tencent Cloud eKYC");
            }
        }

        KycVerificationSession session = new KycVerificationSession();
        session.setUserId(userId);
        session.setProvider(provider);
        session.setBizToken(bizToken);
        session.setRuleId(ruleId);
        session.setScene((scene == null || scene.isBlank()) ? "GENERAL" : scene.trim().toUpperCase());
        session.setStatus("PENDING");
        session.setExpiresAt(expiresAt);
        session.setCreatedAt(now);
        session.setUpdatedAt(now);
        sessionMapper.insert(session);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("provider", provider);
        result.put("configured", true);
        result.put("bizToken", bizToken);
        result.put("redirectUrl", redirectUrl);
        result.put("expiresAt", expiresAt);
        return result;
    }

    @Transactional
    public UserKycProfile recordVerifiedResult(Long userId, String provider, String subjectHash,
                                               String maskedName, String idTail4, String level) {
        int maxAccounts = Math.max(1, configService.getInt("kyc.max_accounts_per_identity", 1));
        if (subjectHash != null && !subjectHash.isBlank()) {
            Long existingCount = profileMapper.selectCount(new LambdaQueryWrapper<UserKycProfile>()
                    .eq(UserKycProfile::getSubjectHash, subjectHash)
                    .eq(UserKycProfile::getStatus, "VERIFIED")
                    .ne(UserKycProfile::getUserId, userId));
            if (existingCount != null && existingCount >= maxAccounts) {
                throw new BusinessException(ErrorCode.CONFLICT, "Identity already bound to maximum allowed accounts");
            }
        }
        int validityDays = Math.max(1, configService.getInt("kyc.validity_days", 365));
        OffsetDateTime now = OffsetDateTime.now();
        UserKycProfile profile = profileMapper.selectById(userId);
        if (profile == null) {
            profile = new UserKycProfile();
            profile.setUserId(userId);
        }
        profile.setProvider(provider);
        profile.setKycLevel(level == null ? "STRONG" : level);
        profile.setStatus("VERIFIED");
        profile.setSubjectHash(subjectHash);
        profile.setMaskedName(maskedName == null ? "" : maskedName);
        profile.setIdTail4(idTail4 == null ? "" : idTail4);
        profile.setVerifiedAt(now);
        profile.setExpiresAt(now.plusDays(validityDays));
        profile.setUpdatedAt(now);
        if (profileMapper.selectById(userId) == null) {
            profileMapper.insert(profile);
        } else {
            profileMapper.updateById(profile);
        }
        return profile;
    }

    private boolean hasTencentCredentials() {
        return !envOrConfig("TENCENT_CLOUD_SECRET_ID", "kyc.tencent.secret_id").isBlank()
                && !envOrConfig("TENCENT_CLOUD_SECRET_KEY", "kyc.tencent.secret_key").isBlank()
                && !configService.getString("kyc.tencent.rule_id", "").isBlank();
    }

    private String envOrConfig(String envKey, String cfgKey) {
        String env = System.getenv(envKey);
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        return configService.getString(cfgKey, "").trim();
    }
}
