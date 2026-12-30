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
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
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
    private static final int MAX_PASSKEYS_PER_USER = 10;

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
        if (expected == null || challenge == null || !MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                challenge.getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid or expired WebAuthn registration challenge");
        }
        if (credentialId == null || credentialId.isBlank() || credentialId.trim().length() > 512) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid WebAuthn credential id");
        }
        String cleanCredentialId = credentialId.trim();
        String alg = (algorithm == null || algorithm.isBlank()) ? "ES256" : algorithm.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("ES256", "RS256").contains(alg)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported WebAuthn algorithm: " + alg);
        }
        if (publicKeySpkiB64 == null || publicKeySpkiB64.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Missing WebAuthn public key");
        }
        parsePublicKey(publicKeySpkiB64, alg);
        String cleanLabel = label == null || label.isBlank() ? "Passkey" : label.trim();
        if (cleanLabel.length() > 80) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Passkey label is too long");
        }
        Long existingCount = credentialMapper.selectCount(new LambdaQueryWrapper<UserWebauthnCredential>()
                .eq(UserWebauthnCredential::getUserId, userId));
        if (existingCount != null && existingCount >= MAX_PASSKEYS_PER_USER) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many passkeys registered for this account");
        }
        UserWebauthnCredential duplicate = credentialMapper.selectOne(new LambdaQueryWrapper<UserWebauthnCredential>()
                .eq(UserWebauthnCredential::getCredentialId, cleanCredentialId));
        if (duplicate != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "Passkey credential is already registered");
        }
        if (!Boolean.TRUE.equals(redis.delete(REG_CHAL_PREFIX + userId))) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "WebAuthn registration challenge already used");
        }

        UserWebauthnCredential cred = new UserWebauthnCredential();
        cred.setUserId(userId);
        cred.setCredentialId(cleanCredentialId);
        cred.setLabel(cleanLabel);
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
        User u = null;
        if (identifier != null && !identifier.isBlank()) {
            String norm = identifier.trim();
            u = norm.contains("@")
                    ? userMapper.findByEmailActive(norm.toLowerCase(Locale.ROOT))
                    : userMapper.findByUsernameActive(norm);
        }
        // Bind a named-account challenge to that account. Discoverable/usernameless logins use an empty binding
        // and are matched by the credential id during verification.
        String binding = u == null ? "" : String.valueOf(u.getId());
        redis.opsForValue().set(LOGIN_CHAL_PREFIX + chalHash, binding, Duration.ofSeconds(ttl));
        List<String> allowCredentialIds = List.of();
        if (u != null) {
            allowCredentialIds = credentialMapper.selectList(new LambdaQueryWrapper<UserWebauthnCredential>()
                            .eq(UserWebauthnCredential::getUserId, u.getId()))
                    .stream().map(UserWebauthnCredential::getCredentialId).toList();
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
                                                              String userAgent) {
        assertEnabled();
        if (credentialId == null || credentialId.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Missing passkey credential id");
        }
        UserWebauthnCredential cred = credentialMapper.selectOne(new LambdaQueryWrapper<UserWebauthnCredential>()
                .eq(UserWebauthnCredential::getCredentialId, credentialId.trim()));
        if (cred == null) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Unknown passkey credential");
        }

        byte[] clientDataBytes;
        byte[] authDataBytes;
        byte[] sigBytes;
        try {
            clientDataBytes = Base64.getUrlDecoder().decode(clientDataJsonB64);
            authDataBytes = Base64.getUrlDecoder().decode(authenticatorDataB64);
            sigBytes = Base64.getUrlDecoder().decode(signatureB64);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Malformed WebAuthn assertion encoding");
        }

        JsonNode clientData;
        try {
            clientData = jsonMapper.readTree(new String(clientDataBytes, StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Malformed clientDataJSON");
        }
        if (clientData == null || !clientData.isObject()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Malformed clientDataJSON");
        }
        String type = clientData.path("type").isString() ? clientData.path("type").asString("") : "";
        if (!"webauthn.get".equals(type)) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Invalid WebAuthn assertion type");
        }
        String challenge = clientData.path("challenge").isString() ? clientData.path("challenge").asString("") : "";
        if (challenge.isBlank()) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Missing WebAuthn challenge");
        }
        String rpId = configService.getString("auth.webauthn.rp_id");
        String origin = clientData.path("origin").isString() ? clientData.path("origin").asString("") : "";
        if (!isAllowedOrigin(origin, rpId)) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "WebAuthn origin mismatch");
        }
        if (authDataBytes.length < 37) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Malformed authenticatorData");
        }
        byte[] rpIdHash;
        try {
            rpIdHash = MessageDigest.getInstance("SHA-256").digest(rpId.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Unable to verify WebAuthn relying party");
        }
        if (!MessageDigest.isEqual(Arrays.copyOfRange(authDataBytes, 0, 32), rpIdHash)) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "WebAuthn RP ID mismatch");
        }
        int flags = authDataBytes[32] & 0xFF;
        if ((flags & 0x01) == 0) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "WebAuthn user presence flag missing");
        }
        long authSignCount = ((long) (authDataBytes[33] & 0xFF) << 24)
                | ((long) (authDataBytes[34] & 0xFF) << 16)
                | ((long) (authDataBytes[35] & 0xFF) << 8)
                | (authDataBytes[36] & 0xFF);

        String chalKey = LOGIN_CHAL_PREFIX + HashUtils.sha256Hex(challenge);
        String boundUserId = redis.opsForValue().get(chalKey);
        if (boundUserId == null) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "WebAuthn login challenge expired or invalid");
        }
        if (!boundUserId.isBlank() && !boundUserId.equals(String.valueOf(cred.getUserId()))) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "WebAuthn challenge does not belong to this credential");
        }
        // Consume the challenge atomically before signature verification so one assertion cannot be replayed.
        if (!Boolean.TRUE.equals(redis.delete(chalKey))) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "WebAuthn login challenge already used");
        }

        // Verify signature over authenticatorData || SHA-256(clientDataJSON)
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
        if ((currentCount > 0 || authSignCount > 0) && authSignCount <= currentCount) {
            throw new BusinessException(ErrorCode.TOKEN_REUSE_DETECTED, "Passkey signCount regression detected");
        }

        cred.setSignCount(authSignCount);
        cred.setLastUsedAt(OffsetDateTime.now());
        credentialMapper.updateById(cred);

        User user = userMapper.selectById(cred.getUserId());
        if (user == null || "DELETED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_DELETED);
        }
        if ("MEMORIALIZED".equals(user.getStatus())) {
            throw new BusinessException(ErrorCode.ACCOUNT_MEMORIALIZED);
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

    private boolean isAllowedOrigin(String origin, String rpId) {
        if (origin == null || origin.isBlank() || rpId == null || rpId.isBlank()) {
            return false;
        }
        String normalized = origin.trim().toLowerCase(Locale.ROOT);
        String rp = rpId.trim().toLowerCase(Locale.ROOT);
        if (("https://" + rp).equals(normalized)) {
            return true;
        }
        if (("localhost".equals(rp) || "127.0.0.1".equals(rp))
                && normalized.matches("^http://(localhost|127\\.0\\.0\\.1)(:\\d{1,5})?$")) {
            return true;
        }
        try {
            List<String> allowed = configService.getCsvList("auth.cors.allowed_origins");
            if (allowed != null) {
                for (String candidate : allowed) {
                    if (candidate != null && normalized.equals(candidate.trim().toLowerCase(Locale.ROOT))) {
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {
            // Missing CORS config should not widen allowed origins.
        }
        return false;
    }

    private PublicKey parsePublicKey(String spkiB64, String alg) {
        try {
            byte[] der = Base64.getDecoder().decode(spkiB64.trim());
            KeyFactory kf = KeyFactory.getInstance("RS256".equals(alg) ? "RSA" : "EC");
            PublicKey key = kf.generatePublic(new X509EncodedKeySpec(der));
            if ("RS256".equals(alg)) {
                if (!(key instanceof RSAPublicKey rsa) || rsa.getModulus().bitLength() < 2048) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "RS256 public key must be at least 2048 bits");
                }
            } else {
                if (!(key instanceof ECPublicKey ec)) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "ES256 public key must use P-256");
                }
                AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
                params.init(new ECGenParameterSpec("secp256r1"));
                ECParameterSpec p256 = params.getParameterSpec(ECParameterSpec.class);
                if (!p256.getCurve().equals(ec.getParams().getCurve())
                        || !p256.getGenerator().equals(ec.getParams().getGenerator())
                        || !p256.getOrder().equals(ec.getParams().getOrder())
                        || p256.getCofactor() != ec.getParams().getCofactor()) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "ES256 public key must use P-256");
                }
            }
            return key;
        } catch (BusinessException e) {
            throw e;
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