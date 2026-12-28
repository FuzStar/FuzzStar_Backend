package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.security.idp.JwkKeyManager;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Hardened JWT service:
 * - Asymmetric ES256/RS256 only (explicit algorithm allowlist, rejects alg=none / HS256 downgrade)
 * - Short-lived access token with minimal non-PII claims (sub, role, ver, jti, token_type)
 * - Redis JTI blacklist for instant revocation
 */
@Service
public class JwtTokenService {
    private static final Set<JWSAlgorithm> ALLOWED_ALGS = Set.of(JWSAlgorithm.ES256, JWSAlgorithm.RS256);
    private static final String JTI_BLACKLIST_PREFIX = "fs:jwt:bl:";

    private final JwkKeyManager keyManager;
    private final DynamicConfigService configService;
    private final BootstrapProperties bootstrapProperties;
    private final StringRedisTemplate redis;

    public JwtTokenService(JwkKeyManager keyManager,
                           DynamicConfigService configService,
                           BootstrapProperties bootstrapProperties,
                           StringRedisTemplate redis) {
        this.keyManager = keyManager;
        this.configService = configService;
        this.bootstrapProperties = bootstrapProperties;
        this.redis = redis;
    }

    public IssuedAccessToken issueAccessToken(User user) {
        return issueAccessToken(user, null);
    }

    public IssuedAccessToken issueAccessToken(User user, String dpopJkt) {
        JWK jwk = keyManager.getActiveSigningKey();
        JWSAlgorithm alg = JWSAlgorithm.parse(jwk.getAlgorithm().getName());
        long ttlSeconds = configService.getLong("auth.jwt.access_ttl_seconds");
        String audience = configService.getString("auth.jwt.audience");
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(ttlSeconds);
        String jti = UUID.randomUUID().toString().replace("-", "");

        JWTClaimsSet.Builder claimsBuilder = new JWTClaimsSet.Builder()
                .issuer(bootstrapProperties.getIssuerUri())
                .audience(audience)
                .subject(String.valueOf(user.getId()))
                .issueTime(Date.from(now))
                .notBeforeTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .jwtID(jti)
                .claim("token_type", "access")
                .claim("username", user.getUsername())
                .claim("role", user.getRole())
                .claim("ver", user.getSecurityVersion());
        if (dpopJkt != null && !dpopJkt.isBlank()) {
            claimsBuilder.claim("cnf", Map.of("jkt", dpopJkt));
        }
        JWTClaimsSet claims = claimsBuilder.build();

        try {
            JWSHeader header = new JWSHeader.Builder(alg).keyID(jwk.getKeyID()).build();
            SignedJWT signedJwt = new SignedJWT(header, claims);
            signedJwt.sign(createSigner(jwk));
            return new IssuedAccessToken(signedJwt.serialize(), jti, expiresAt);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign JWT", e);
        }
    }

    public AuthPrincipal verifyAccessToken(String rawToken) {
        return verifyAccessTokenWithCnf(rawToken).principal();
    }

    public VerifiedAccessToken verifyAccessTokenWithCnf(String rawToken) {
        try {
            SignedJWT jwt = SignedJWT.parse(rawToken);
            JWSHeader header = jwt.getHeader();
            JWSAlgorithm alg = header.getAlgorithm();
            if (alg == null || !ALLOWED_ALGS.contains(alg)) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Disallowed JWT algorithm");
            }
            String kid = header.getKeyID();
            if (kid == null || kid.isBlank()) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Missing JWT kid");
            }
            JWK key = keyManager.getVerificationKey(kid);
            if (key == null || key.getAlgorithm() == null || !alg.getName().equals(key.getAlgorithm().getName())
                    || !jwt.verify(createVerifier(key))) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid JWT signature");
            }

            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Instant now = Instant.now();
            if (claims.getExpirationTime() == null || claims.getExpirationTime().toInstant().isBefore(now)) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "JWT expired");
            }
            if (claims.getNotBeforeTime() != null && claims.getNotBeforeTime().toInstant().isAfter(now.plusSeconds(5))) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "JWT not yet valid");
            }
            if (!bootstrapProperties.getIssuerUri().equals(claims.getIssuer())) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid JWT issuer");
            }
            String expectedAud = configService.getString("auth.jwt.audience");
            List<String> auds = claims.getAudience();
            if (auds == null || !auds.contains(expectedAud)) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid JWT audience");
            }
            if (!"access".equals(claims.getStringClaim("token_type"))) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid token_type");
            }
            String jti = claims.getJWTID();
            if (jti == null || Boolean.TRUE.equals(redis.hasKey(JTI_BLACKLIST_PREFIX + jti))) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Token has been revoked");
            }

            Long userId = Long.parseLong(claims.getSubject());
            String username = claims.getStringClaim("username");
            String role = claims.getStringClaim("role");
            int ver = claims.getIntegerClaim("ver");
            String dpopJkt = null;
            Object cnfObj = claims.getClaim("cnf");
            if (cnfObj instanceof Map<?, ?> cnfMap && cnfMap.get("jkt") != null) {
                dpopJkt = String.valueOf(cnfMap.get("jkt"));
            }
            return new VerifiedAccessToken(new AuthPrincipal(userId, username, role, ver, jti), dpopJkt);
        } catch (BusinessException be) {
            throw be;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Malformed JWT");
        }
    }

    public void revokeJti(String jti, Duration ttl) {
        if (jti != null && !jti.isBlank() && ttl != null && !ttl.isNegative() && !ttl.isZero()) {
            redis.opsForValue().set(JTI_BLACKLIST_PREFIX + jti, "1", ttl);
        }
    }

    private JWSSigner createSigner(JWK jwk) throws Exception {
        if (jwk instanceof ECKey ecKey) {
            return new ECDSASigner(ecKey);
        }
        if (jwk instanceof RSAKey rsaKey) {
            return new RSASSASigner(rsaKey);
        }
        throw new IllegalArgumentException("Unsupported JWK type: " + jwk.getKeyType());
    }

    private JWSVerifier createVerifier(JWK jwk) throws Exception {
        if (jwk instanceof ECKey ecKey) {
            return new ECDSAVerifier(ecKey.toPublicJWK());
        }
        if (jwk instanceof RSAKey rsaKey) {
            return new RSASSAVerifier(rsaKey.toPublicJWK());
        }
        throw new IllegalArgumentException("Unsupported JWK type: " + jwk.getKeyType());
    }

    public record IssuedAccessToken(String token, String jti, Instant expiresAt) {}

    public record VerifiedAccessToken(AuthPrincipal principal, String dpopJkt) {}
}
