package com.fuzstar.backend.security.dpop;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Locale;
import java.util.Set;

/**
 * RFC 9449 DPoP (Demonstrating Proof-of-Possession) verifier.
 * Verifies ES256/RS256 proof signature, htm, htu, iat, optional ath, and Redis jti replay protection.
 */
@Service
public class DpopProofService {
    private static final String JTI_REPLAY_PREFIX = "fs:dpop:jti:";
    private static final Set<JWSAlgorithm> ALLOWED_ALGS = Set.of(JWSAlgorithm.ES256, JWSAlgorithm.RS256);

    private final DynamicConfigService configService;
    private final StringRedisTemplate redis;

    public DpopProofService(DynamicConfigService configService, StringRedisTemplate redis) {
        this.configService = configService;
        this.redis = redis;
    }

    public String resolveMode() {
        try {
            String mode = configService.getString("auth.dpop.mode");
            if (mode == null || mode.isBlank()) {
                return "OPTIONAL";
            }
            return mode.trim().toUpperCase(Locale.ROOT);
        } catch (Exception e) {
            return "OPTIONAL";
        }
    }

    public String verifyProofAndExtractJkt(String dpopHeader,
                                           String httpMethod,
                                           String requestUri,
                                           String rawAccessToken) {
        if (dpopHeader == null || dpopHeader.isBlank()) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Missing DPoP proof header");
        }
        try {
            SignedJWT proof = SignedJWT.parse(dpopHeader.trim());
            JWSHeader header = proof.getHeader();
            JOSEObjectType typ = header.getType();
            if (typ == null || !"dpop+jwt".equalsIgnoreCase(typ.getType())) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid DPoP proof typ");
            }
            JWSAlgorithm alg = header.getAlgorithm();
            if (alg == null || !ALLOWED_ALGS.contains(alg)) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Disallowed DPoP proof algorithm");
            }
            JWK jwk = header.getJWK();
            if (jwk == null || jwk.isPrivate()) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "DPoP proof must embed a public JWK");
            }
            JWSVerifier verifier = createVerifier(jwk);
            if (!proof.verify(verifier)) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid DPoP proof signature");
            }

            JWTClaimsSet claims = proof.getJWTClaimsSet();
            String htm = claims.getStringClaim("htm");
            if (htm == null || httpMethod == null || !htm.equalsIgnoreCase(httpMethod)) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "DPoP htm mismatch");
            }

            String htu = claims.getStringClaim("htu");
            if (htu == null || htu.isBlank()) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Missing DPoP htu");
            }
            URI uri = URI.create(htu.trim());
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null || uri.getHost().isBlank()) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid DPoP htu");
            }
            if (!normalizePath(uri.getRawPath()).equals(normalizePath(requestUri))) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "DPoP htu path mismatch");
            }

            Date iat = claims.getIssueTime();
            long maxSkew = safeLong("auth.dpop.max_clock_skew_seconds", 60L);
            if (iat == null || Math.abs(Instant.now().getEpochSecond() - iat.toInstant().getEpochSecond()) > maxSkew) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "DPoP proof iat out of acceptable window");
            }

            if (rawAccessToken != null) {
                String ath = claims.getStringClaim("ath");
                String expectedAth = computeAccessTokenHash(rawAccessToken);
                if (ath == null || !MessageDigest.isEqual(
                        ath.getBytes(StandardCharsets.UTF_8),
                        expectedAth.getBytes(StandardCharsets.UTF_8))) {
                    throw new BusinessException(ErrorCode.TOKEN_INVALID, "DPoP ath mismatch");
                }
            }

            String jti = claims.getJWTID();
            if (jti == null || jti.isBlank() || jti.length() > 128) {
                throw new BusinessException(ErrorCode.TOKEN_INVALID, "Invalid DPoP jti");
            }
            if (redis != null) {
                long replayTtl = safeLong("auth.dpop.jti_replay_ttl_seconds", 120L);
                Boolean fresh = redis.opsForValue().setIfAbsent(
                        JTI_REPLAY_PREFIX + jti, "1", Duration.ofSeconds(Math.max(10L, replayTtl)));
                if (Boolean.FALSE.equals(fresh)) {
                    throw new BusinessException(ErrorCode.TOKEN_INVALID, "DPoP proof replay detected");
                }
            }

            return jwk.computeThumbprint("SHA-256").toString();
        } catch (BusinessException be) {
            throw be;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.TOKEN_INVALID, "Malformed DPoP proof");
        }
    }

    public static String computeAccessTokenHash(String rawAccessToken) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(rawAccessToken.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute DPoP ath", e);
        }
    }

    private long safeLong(String key, long fallback) {
        try {
            long val = configService.getLong(key);
            return val > 0 ? val : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String normalizePath(String path) {
        if (path == null || path.isEmpty()) {
            return "/";
        }
        String p = path.trim();
        if (p.length() > 1 && p.endsWith("/")) {
            return p.substring(0, p.length() - 1);
        }
        return p;
    }

    private static JWSVerifier createVerifier(JWK jwk) throws Exception {
        if (jwk instanceof ECKey ecKey) {
            return new ECDSAVerifier(ecKey.toPublicJWK());
        }
        if (jwk instanceof RSAKey rsaKey) {
            return new RSASSAVerifier(rsaKey.toPublicJWK());
        }
        throw new BusinessException(ErrorCode.TOKEN_INVALID, "Unsupported DPoP JWK type");
    }
}
