package com.fuzstar.backend.security.webauthn;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.AuthService;
import com.fuzstar.backend.security.auth.JwtTokenService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import com.fuzstar.backend.security.webauthn.mapper.UserWebauthnCredentialMapper;
import com.fuzstar.backend.security.webauthn.model.UserWebauthnCredential;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * WebAuthn / Passkey (FIDO2) passwordless registration & assertion verification
 * supporting ES256 (ECDSA P-256) and RS256 public keys with monotonic signCount anti-clone protection.
 */
@Service
public class WebAuthnService {
    private static final String REG_CHAL_PREFIX = "fs:wa:reg:";
    private static final String LOGIN_CHAL_PREFIX = "fs:wa:login:";

    private final UserWebauthnCredentialMapper credentialMapper;
    private final UserMapper userMapper;
    private final StringRedisTemplate redis;
    private final DynamicConfigService configService;
    private final JwtTokenService jwtTokenService;
    private final RefreshTokenService refreshTokenService;
    private final AuditLogService auditLogService;
    private final JsonMapper jsonMapper;

    @Autowired
    public WebAuthnService(UserWebauthnCredentialMapper credentialMapper,
                           UserMapper userMapper,
                           StringRedisTemplate redis,
                           DynamicConfigService configService,
                           JwtTokenService jwtTokenService,
                           RefreshTokenService refreshTokenService,
                           @Autowired(required = false) AuditLogService auditLogService,
                           JsonMapper jsonMapper) {
        this.credentialMapper = credentialMapper;
        this.userMapper = userMapper;
        this.redis = redis;
        this.configService = configService;
        this.jwtTokenService = jwtTokenService;
        this.refreshTokenService = refreshTokenService;
        this.auditLogService = auditLogService;
        this.jsonMapper = jsonMapper;
    }

    public Map<String, Object> createRegistrationOptions(Long userId, String username) {
        assertEnabled();
        String challenge = HashUtils.randomToken(32);
        int ttl = getChallengeTtl();
        redis.opsForValue().set(REG_CHAL_PREFIX + userId, challenge, Duration.ofSeconds(ttl));
        return Map.of(
                "challenge", challenge,
                "rp", Map.of(
                        "id", configService.getString("auth.webauthn.rp_id"),
                        "name", configService.getString("auth.webauthn.rp_name")
                ),
                "user", Map.of(
                        "id", String.valueOf(userId),
                        "name", username,
                        "displayName", username
                ),
                "pubKeyCredParams", List.of(
                        Map.of("type", "public-key", "alg", -7),   // ES256
                        Map.of("type", "public-key", "alg", -257)  // RS256
                ),
                "timeout", ttl * 1000L
        );
    }

    public UserWebauthnCredential verifyAndStoreRegistration(Long userId,
                                                             String challenge,
                                                             String credentialId,
                                                             String publicKeySpkiB64,
                                                             String algorithm,
                                                             String label) {
        assertEnabled();
        String expected = redis.opsForValue().get(REG_CHAL_PREFIX + userId);
        if (expected == null || !MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                (challenge == null ? "" : challenge).getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid or expired WebAuthn registration challenge");
        }
        String alg = (algorithm == null || algorithm.isBlank()) ? "ES256" : algorithm.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("ES256", "RS256").contains(alg)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported WebAuthn algorithm: " + alg);
        }
        // Validate SPKI public key bytes
        parsePublicKey(publicKeySpkiB64, alg);

        redis.delete(REG_CHAL_PREFIX + userId);
        UserWebauthnCredential cred = new UserWebauthnCredential();
        cred.setUserId(userId);
        cred.setCredentialId(credentialId.trim());
        cred.setLabel(label == null || label.isBlank() ? "Passkey" : label.trim());
        cred.setPublicKeySpkiB64(publicKeySpkiB64.trim());
        cred.setAlgorithm(alg);
        cred.setSignCount(0L);
        cred.setCreatedAt(OffsetDateTime.now());
        credentialMapper.insert(cred);

        if (auditLogService != null) {
            auditLogService.record(userId, "PASSKEY_REGISTERED", "WEBAUTHN", cred.getId(),
                    Map.of("algorithm", alg, "label", cred.getLabel()));
        }
        return cred;
    }

    public Map<String, Object> createLoginOptions(String identifier) {
        assertEnabled();
        String challenge = HashUtils.randomToken(32);
        int ttl = getChallengeTtl();
        String chalHash = HashUtils.sha256Hex(challenge);
        redis.opsForValue().set(LOGIN_CHAL_PREFIX + chalHash,
                identifier == null ? "" : identifier.trim().toLowerCase(Locale.ROOT),
                Duration.ofSeconds(ttl));
        List<String> allowCredentialIds = List.of();
        if (identifier != null && !identifier.isBlank()) {
            String norm = identifier.trim();
            User u = norm.contains("@")
                    ? userMapper.findByEmailActive(norm.toLowerCase(Locale.ROOT))
                    : userMapper.findByUsernameActive(norm);
            if (u != null) {
                allowCredentialIds = credentialMapper.selectList(new LambdaQueryWrapper<UserWebauthnCredential>()
                                .eq(UserWebauthnCredential::getUserId, u.getId()))
                        .stream().map(UserWebauthnCredential::getCredentialId).toList();
            }
        }
        return Map.of(
                "challenge", challenge,
                "rpId", configService.getString("auth.webauthn.rp_id"),
                "allowCredentialIds", allowCredentialIds,
                "timeout", ttl * 1000L
        );
    }

    public AuthService.TokenPairResponse verifyLoginAssertion(String credentialId,
                                                              String clientDataJsonB64,
                                                              String authenticatorDataB64,
                                                              String signatureB64,
                                                              long newSignCount,
                                                              String userAgent) {
        assertEnabled();
        UserWebauthnCredential cred = credentialMapper.selectOne(new LambdaQueryWrapper<UserWebauthnCredential>()
                .eq(UserWebauthnCredential::getCredentialId, credentialId));
        if (cred == null) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Unknown passkey credential");
        }
        byte[] clientDataBytes = Base64.getUrlDecoder().decode(clientDataJsonB64);
        String challenge;
        try {
            JsonNode clientData = jsonMapper.readTree(new String(clientDataBytes, StandardCharsets.UTF_8));
            challenge = clientData.path("challenge").asString("");
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Malformed clientDataJSON");
        }
        String chalKey = LOGIN_CHAL_PREFIX + HashUtils.sha256Hex(challenge);
        if (!Boolean.TRUE.equals(redis.hasKey(chalKey))) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "WebAuthn login challenge expired or invalid");
        }

        // Verify signature over authenticatorData || SHA-256(clientDataJSON)
        byte[] authDataBytes = Base64.getUrlDecoder().decode(authenticatorDataB64);
        byte[] sigBytes = Base64.getUrlDecoder().decode(signatureB64);
        try {
            byte[] clientHash = MessageDigest.getInstance("SHA-256").digest(clientDataBytes);
            byte[] signedPayload = new byte[authDataBytes.length + clientHash.length];
            System.arraycopy(authDataBytes, 0, signedPayload, 0, authDataBytes.length);
            System.arraycopy(clientHash, 0, signedPayload, authDataBytes.length, clientHash.length);

            PublicKey pubKey = parsePublicKey(cred.getPublicKeySpkiB64(), cred.getAlgorithm());
            String jcaAlg = "RS256".equals(cred.getAlgorithm()) ? "SHA256withRSA" : "SHA256withECDSA";
            Signature verifier = Signature.getInstance(jcaAlg);
            verifier.initVerify(pubKey);
            verifier.update(signedPayload);
            if (!verifier.verify(sigBytes)) {
                throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Invalid passkey signature");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Passkey signature verification failed");
        }

        // Monotonic signCount anti-clone check (when either stored or new count > 0)
        long currentCount = cred.getSignCount() == null ? 0L : cred.getSignCount();
        if ((currentCount > 0 || newSignCount > 0) && newSignCount <= currentCount) {
            throw new BusinessException(ErrorCode.TOKEN_REUSE_DETECTED, "Passkey signCount regression detected");
        }

        redis.delete(chalKey);
        cred.setSignCount(newSignCount);
        cred.setLastUsedAt(OffsetDateTime.now());
        credentialMapper.updateById(cred);

        User user = userMapper.selectById(cred.getUserId());
        if (user == null || "DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        user.setLastLoginAt(OffsetDateTime.now());
        userMapper.updateById(user);
        if (auditLogService != null) {
            auditLogService.record(user.getId(), "LOGIN_PASSKEY", "WEBAUTHN", cred.getId(), Map.of());
        }

        String deviceHash = HashUtils.sha256Hex(userAgent == null ? "" : userAgent);
        JwtTokenService.IssuedAccessToken access = jwtTokenService.issueAccessToken(user);
        RefreshTokenService.IssuedRefreshToken refresh = refreshTokenService.issueNewFamily(user.getId(), deviceHash, userAgent);
        return new AuthService.TokenPairResponse(
                access.token(), access.expiresAt(),
                refresh.token(), refresh.expiresAt(),
                refresh.familyId(), user.getId(),
                user.getUsername(), user.getRole(), user.getStatus()
        );
    }

    public List<UserWebauthnCredential> listForUser(Long userId) {
        List<UserWebauthnCredential> rows = credentialMapper.selectList(
                new LambdaQueryWrapper<UserWebauthnCredential>()
                        .eq(UserWebauthnCredential::getUserId, userId)
                        .orderByDesc(UserWebauthnCredential::getCreatedAt));
        rows.forEach(r -> r.setPublicKeySpkiB64(""));
        return rows;
    }

    public void deleteForUser(Long userId, Long id) {
        UserWebauthnCredential c = credentialMapper.selectById(id);
        if (c == null || !userId.equals(c.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Passkey not found");
        }
        credentialMapper.deleteById(id);
    }

    private PublicKey parsePublicKey(String spkiB64, String alg) {
        try {
            byte[] der = Base64.getDecoder().decode(spkiB64.trim());
            KeyFactory kf = KeyFactory.getInstance("RS256".equals(alg) ? "RSA" : "EC");
            return kf.generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid SPKI public key for " + alg);
        }
    }

    private void assertEnabled() {
        if (!configService.getBoolean("feature.passkey.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Passkey login is currently disabled");
        }
    }

    private int getChallengeTtl() {
        int ttl = configService.getInt("auth.webauthn.challenge_ttl_seconds");
        return ttl <= 0 ? 300 : ttl;
    }
}
