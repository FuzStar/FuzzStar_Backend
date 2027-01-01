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
import tools.jackson.core.type.TypeReference;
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
import java.util.List;
import java.util.Locale;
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
        String provider = configService.getString("kyc.provider", "TENCENT_CLOUD").trim().toUpperCase(Locale.ROOT);
        boolean configured = isProviderReady(provider);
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

    public void requireKycForScene(Long userId, String scene) {
        if (scene == null || scene.isBlank()) {
            return;
        }
        String provider = configService.getString("kyc.provider", "TENCENT_CLOUD").trim().toUpperCase(Locale.ROOT);
        if ("DISABLED".equals(provider) || !isProviderReady(provider)) {
            // Graceful degradation when external eKYC credentials are not configured yet
            return;
        }
        List<String> requiredScenes = parseRequiredScenes();
        String normScene = scene.trim().toUpperCase(Locale.ROOT);
        if (!requiredScenes.contains(normScene)) {
            return;
        }
        if (!isUserVerified(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Strong eKYC verification required for: " + normScene);
        }
    }

    public boolean isUserVerified(Long userId) {
        if (userId == null) {
            return false;
        }
        UserKycProfile profile = profileMapper.selectById(userId);
        if (profile == null || !"VERIFIED".equalsIgnoreCase(profile.getStatus())) {
            return false;
        }
        return profile.getExpiresAt() == null || profile.getExpiresAt().isAfter(OffsetDateTime.now());
    }

    @Transactional
    public Map<String, Object> createSession(Long userId, String scene, String returnUrl) {
        String provider = configService.getString("kyc.provider", "TENCENT_CLOUD").trim().toUpperCase(Locale.ROOT);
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
        session.setScene((scene == null || scene.isBlank()) ? "GENERAL" : scene.trim().toUpperCase(Locale.ROOT));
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

    /**
     * Completes an eKYC session by querying Tencent Cloud GetDetectInfoEnhanced (or MOCK in dev/test).
     * Never logs or persists plaintext national ID numbers.
     */
    @Transactional
    public UserKycProfile completeSession(Long userId, String bizToken) {
        if (bizToken == null || bizToken.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "bizToken is required");
        }
        KycVerificationSession session = sessionMapper.selectOne(new LambdaQueryWrapper<KycVerificationSession>()
                .eq(KycVerificationSession::getBizToken, bizToken.trim()));
        if (session == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "eKYC session not found");
        }
        if (!session.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Cannot complete another user's eKYC session");
        }
        if ("VERIFIED".equalsIgnoreCase(session.getStatus())) {
            return profileMapper.selectById(userId);
        }
        if (session.getExpiresAt() != null && session.getExpiresAt().isBefore(OffsetDateTime.now())) {
            session.setStatus("EXPIRED");
            session.setUpdatedAt(OffsetDateTime.now());
            sessionMapper.updateById(session);
            throw new BusinessException(ErrorCode.CONFLICT, "eKYC session has expired");
        }

        String provider = session.getProvider();
        String subjectHash;
        String maskedName;
        String idTail4;

        if ("MOCK".equalsIgnoreCase(provider)) {
            subjectHash = hashSubject("MOCK:" + userId);
            maskedName = "*测";
            idTail4 = "001X";
        } else if ("TENCENT_CLOUD".equalsIgnoreCase(provider)) {
            String secretId = envOrConfig("TENCENT_CLOUD_SECRET_ID", "kyc.tencent.secret_id");
            String secretKey = envOrConfig("TENCENT_CLOUD_SECRET_KEY", "kyc.tencent.secret_key");
            String ruleId = session.getRuleId() == null || session.getRuleId().isBlank()
                    ? configService.getString("kyc.tencent.rule_id", "") : session.getRuleId();
            if (secretId.isBlank() || secretKey.isBlank() || ruleId.isBlank()) {
                throw new BusinessException(ErrorCode.CONFLICT, "Tencent Cloud eKYC credentials are not configured");
            }
            String endpoint = configService.getString("kyc.tencent.endpoint", "https://faceid.tencentcloudapi.com");
            String region = configService.getString("kyc.tencent.region", "ap-guangzhou");
            String host = URI.create(endpoint).getHost();
            Map<String, Object> bodyMap = new LinkedHashMap<>();
            bodyMap.put("BizToken", session.getBizToken());
            bodyMap.put("RuleId", ruleId);
            bodyMap.put("InfoType", "1"); // Text verification result only (no raw face frames stored)
            String payload = jsonMapper.writeValueAsString(bodyMap);
            Map<String, String> headers = Tc3Signer.sign(secretId, secretKey, "faceid", host,
                    "GetDetectInfoEnhanced", "2018-03-01", region, payload, Instant.now());
            try {
                HttpRequest.Builder req = HttpRequest.newBuilder()
                        .uri(URI.create(endpoint))
                        .timeout(Duration.ofSeconds(5))
                        .POST(HttpRequest.BodyPublishers.ofString(payload));
                headers.forEach(req::header);
                HttpResponse<String> resp = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString());
                JsonNode root = jsonMapper.readTree(resp.body()).path("Response");
                if (root.has("Error")) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                            "Tencent Cloud GetDetectInfoEnhanced error: " + root.path("Error").path("Message").asText("unknown"));
                }
                JsonNode textNode = root.path("Text");
                int errCode = textNode.path("ErrCode").asInt(-1);
                if (errCode != 0) {
                    session.setStatus("REJECTED");
                    session.setUpdatedAt(OffsetDateTime.now());
                    sessionMapper.updateById(session);
                    throw new BusinessException(ErrorCode.FORBIDDEN,
                            "eKYC verification failed (code=" + errCode + ")");
                }
                // Process sensitive fields strictly in transient memory; never log or store plaintext IdCard
                String rawIdCard = textNode.path("IdCard").asText("").trim().toUpperCase(Locale.ROOT);
                String rawName = textNode.path("Name").asText("").trim();
                if (rawIdCard.length() < 4) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Incomplete identity digest from provider");
                }
                subjectHash = hashSubject(rawIdCard);
                maskedName = maskName(rawName);
                idTail4 = rawIdCard.substring(rawIdCard.length() - 4);
            } catch (BusinessException be) {
                throw be;
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Failed to verify Tencent Cloud eKYC result");
            }
        } else {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported eKYC provider: " + provider);
        }

        session.setStatus("VERIFIED");
        session.setUpdatedAt(OffsetDateTime.now());
        sessionMapper.updateById(session);
        return recordVerifiedResult(userId, provider, subjectHash, maskedName, idTail4, "STRONG");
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
        UserKycProfile existing = profileMapper.selectById(userId);
        UserKycProfile profile = existing == null ? new UserKycProfile() : existing;
        profile.setUserId(userId);
        profile.setProvider(provider);
        profile.setKycLevel(level == null ? "STRONG" : level);
        profile.setStatus("VERIFIED");
        profile.setSubjectHash(subjectHash);
        profile.setMaskedName(maskedName == null ? "" : maskedName);
        profile.setIdTail4(idTail4 == null ? "" : idTail4);
        profile.setVerifiedAt(now);
        profile.setExpiresAt(now.plusDays(validityDays));
        profile.setUpdatedAt(now);
        if (existing == null) {
            profileMapper.insert(profile);
        } else {
            profileMapper.updateById(profile);
        }
        return profile;
    }

    private String hashSubject(String rawId) {
        String salt = envOrConfig("JWK_MASTER_KEY", "kyc.subject_hash_salt");
        return Tc3Signer.sha256Hex("fuzzstar-kyc:" + salt + ":" + rawId);
    }

    private static String maskName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "";
        }
        if (rawName.length() == 1) {
            return "*";
        }
        return "*".repeat(Math.min(3, rawName.length() - 1)) + rawName.charAt(rawName.length() - 1);
    }

    private List<String> parseRequiredScenes() {
        String raw = configService.getString("kyc.required_scenes", "[]");
        try {
            List<String> list = jsonMapper.readValue(raw, new TypeReference<>() {});
            return list == null ? List.of() : list.stream()
                    .filter(s -> s != null && !s.isBlank())
                    .map(s -> s.trim().toUpperCase(Locale.ROOT))
                    .toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    private boolean isProviderReady(String provider) {
        if ("DISABLED".equals(provider)) return false;
        if ("MOCK".equals(provider)) return true;
        if ("TENCENT_CLOUD".equals(provider)) return hasTencentCredentials();
        return false;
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
        String cfg = configService.getString(cfgKey, "");
        return cfg == null ? "" : cfg.trim();
    }
}
