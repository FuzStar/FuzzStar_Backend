package com.fuzstar.backend.security.dpop;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.AuthStateCache;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.penalty.PenaltyGuardService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.auth.JwtAuthenticationFilter;
import com.fuzstar.backend.security.auth.JwtTokenService;
import com.fuzstar.backend.security.idp.JwkKeyManager;
import com.fuzstar.backend.security.stepup.StepUpAuthService;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DpopAndStepUpHardeningTest {

    private static String signProof(ECKey key, String method, String htu, String accessToken, Instant iat, String jti, boolean includePrivate) throws Exception {
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.ES256)
                .type(new JOSEObjectType("dpop+jwt"))
                .jwk(includePrivate ? key : key.toPublicJWK())
                .build();
        JWTClaimsSet.Builder cb = new JWTClaimsSet.Builder()
                .jwtID(jti)
                .issueTime(Date.from(iat))
                .claim("htm", method)
                .claim("htu", htu);
        if (accessToken != null) {
            cb.claim("ath", DpopProofService.computeAccessTokenHash(accessToken));
        }
        SignedJWT jwt = new SignedJWT(header, cb.build());
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }

    @Test
    @SuppressWarnings("unchecked")
    void dpopProofShouldVerifyValidProofAndRejectTamperingAndReplay() throws Exception {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getString("auth.dpop.mode")).thenReturn("OPTIONAL");
        when(cfg.getLong("auth.dpop.max_clock_skew_seconds")).thenReturn(60L);
        when(cfg.getLong("auth.dpop.jti_replay_ttl_seconds")).thenReturn(120L);

        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        DpopProofService service = new DpopProofService(cfg, redis);

        ECKey clientKey = new ECKeyGenerator(Curve.P_256).generate();
        String expectedJkt = clientKey.toPublicJWK().computeThumbprint("SHA-256").toString();

        String valid = signProof(clientKey, "GET", "https://api.fuzzstar.org/api/v1/auth/sessions",
                "tok-123", Instant.now(), "jti-1", false);
        assertThat(service.verifyProofAndExtractJkt(valid, "GET", "/api/v1/auth/sessions", "tok-123"))
                .isEqualTo(expectedJkt);

        // Wrong HTTP method
        assertThatThrownBy(() -> service.verifyProofAndExtractJkt(valid, "POST", "/api/v1/auth/sessions", "tok-123"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);

        // Wrong ath
        assertThatThrownBy(() -> service.verifyProofAndExtractJkt(valid, "GET", "/api/v1/auth/sessions", "other-tok"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);

        // Wrong path
        assertThatThrownBy(() -> service.verifyProofAndExtractJkt(valid, "GET", "/api/v1/artworks", "tok-123"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);

        // Embedded private key rejected (craft raw header because Nimbus refuses private JWK in builder)
        String rawPrivHeader = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"typ\":\"dpop+jwt\",\"alg\":\"ES256\",\"jwk\":" + clientKey.toJSONString() + "}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String[] parts = valid.split("\\.");
        String privProof = rawPrivHeader + "." + parts[1] + "." + parts[2];
        assertThatThrownBy(() -> service.verifyProofAndExtractJkt(privProof, "GET", "/api/v1/auth/sessions", "tok-123"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);

        // Expired iat rejected
        String oldProof = signProof(clientKey, "GET", "https://api.fuzzstar.org/api/v1/auth/sessions",
                "tok-123", Instant.now().minusSeconds(300), "jti-old", false);
        assertThatThrownBy(() -> service.verifyProofAndExtractJkt(oldProof, "GET", "/api/v1/auth/sessions", "tok-123"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);

        // Replay rejected
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);
        assertThatThrownBy(() -> service.verifyProofAndExtractJkt(valid, "GET", "/api/v1/auth/sessions", "tok-123"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    @Test
    @SuppressWarnings("unchecked")
    void jwtAndFilterShouldBindCnfJktAndRejectBearerDowngradeOrWrongKey() throws Exception {
        SecurityContextHolder.clearContext();
        ECKey serverKey = new ECKeyGenerator(Curve.P_256)
                .keyID("srv-1")
                .algorithm(JWSAlgorithm.ES256)
                .generate();
        ECKey clientKey = new ECKeyGenerator(Curve.P_256).generate();
        ECKey attackerKey = new ECKeyGenerator(Curve.P_256).generate();
        String clientJkt = clientKey.toPublicJWK().computeThumbprint("SHA-256").toString();

        JwkKeyManager keyManager = mock(JwkKeyManager.class);
        when(keyManager.getActiveSigningKey()).thenReturn(serverKey);
        when(keyManager.getVerificationKey("srv-1")).thenReturn(serverKey.toPublicJWK());

        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getLong("auth.jwt.access_ttl_seconds")).thenReturn(300L);
        when(cfg.getString("auth.jwt.audience")).thenReturn("fuzzstar-api");
        when(cfg.getString("auth.dpop.mode")).thenReturn("OPTIONAL");
        when(cfg.getLong("auth.dpop.max_clock_skew_seconds")).thenReturn(60L);
        when(cfg.getLong("auth.dpop.jti_replay_ttl_seconds")).thenReturn(120L);

        BootstrapProperties props = new BootstrapProperties();
        props.setIssuerUri("https://api.fuzzstar.org");

        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.hasKey(anyString())).thenReturn(false);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        JwtTokenService jwtService = new JwtTokenService(keyManager, cfg, props, redis);
        User user = new User();
        user.setId(42L);
        user.setUsername("fox");
        user.setRole("USER");
        user.setSecurityVersion(1);
        user.setStatus("ACTIVE");

        JwtTokenService.IssuedAccessToken issued = jwtService.issueAccessToken(user, clientJkt);
        JwtTokenService.VerifiedAccessToken verified = jwtService.verifyAccessTokenWithCnf(issued.token());
        assertThat(verified.dpopJkt()).isEqualTo(clientJkt);
        assertThat(verified.principal()).extracting(AuthPrincipal::userId).isEqualTo(42L);

        DpopProofService dpopService = new DpopProofService(cfg, redis);

        UserMapper userMapper = mock(UserMapper.class);
        when(userMapper.selectById(42L)).thenReturn(user);
        PenaltyGuardService penaltyGuard = mock(PenaltyGuardService.class);
        when(penaltyGuard.isBanned(42L)).thenReturn(false);

        AuthStateCache authStateCache = mock(AuthStateCache.class);
        when(authStateCache.getUser(org.mockito.ArgumentMatchers.anyLong(), any())).thenAnswer(inv -> {
            java.util.function.Supplier<User> loader = inv.getArgument(1);
            return loader.get();
        });
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(
                jwtService, userMapper, penaltyGuard, JsonMapper.builder().build(),
                authStateCache, dpopService);

        // 1. Bearer downgrade of sender-constrained JWT -> 401
        MockHttpServletRequest downgradeReq = new MockHttpServletRequest("GET", "/api/v1/auth/sessions");
        downgradeReq.addHeader("Authorization", "Bearer " + issued.token());
        MockHttpServletResponse downgradeRes = new MockHttpServletResponse();
        filter.doFilter(downgradeReq, downgradeRes, new MockFilterChain());
        assertThat(downgradeRes.getStatus()).isEqualTo(401);

        // 2. Wrong DPoP key -> 401
        MockHttpServletRequest wrongKeyReq = new MockHttpServletRequest("GET", "/api/v1/auth/sessions");
        wrongKeyReq.addHeader("Authorization", "DPoP " + issued.token());
        wrongKeyReq.addHeader("DPoP", signProof(attackerKey, "GET", "https://api.fuzzstar.org/api/v1/auth/sessions",
                issued.token(), Instant.now(), UUID.randomUUID().toString(), false));
        MockHttpServletResponse wrongKeyRes = new MockHttpServletResponse();
        filter.doFilter(wrongKeyReq, wrongKeyRes, new MockFilterChain());
        assertThat(wrongKeyRes.getStatus()).isEqualTo(401);

        // 3. Matching DPoP key -> 200 and authenticated
        MockHttpServletRequest okReq = new MockHttpServletRequest("GET", "/api/v1/auth/sessions");
        okReq.addHeader("Authorization", "DPoP " + issued.token());
        okReq.addHeader("DPoP", signProof(clientKey, "GET", "https://api.fuzzstar.org/api/v1/auth/sessions",
                issued.token(), Instant.now(), UUID.randomUUID().toString(), false));
        MockHttpServletResponse okRes = new MockHttpServletResponse();
        filter.doFilter(okReq, okRes, new MockFilterChain());
        assertThat(okRes.getStatus()).isEqualTo(200);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        SecurityContextHolder.clearContext();

        // 4. REQUIRED mode rejects unbound Bearer token
        when(cfg.getString("auth.dpop.mode")).thenReturn("REQUIRED");
        JwtTokenService.IssuedAccessToken unbound = jwtService.issueAccessToken(user);
        MockHttpServletRequest reqBearer = new MockHttpServletRequest("GET", "/api/v1/auth/sessions");
        reqBearer.addHeader("Authorization", "Bearer " + unbound.token());
        MockHttpServletResponse resBearer = new MockHttpServletResponse();
        filter.doFilter(reqBearer, resBearer, new MockFilterChain());
        assertThat(resBearer.getStatus()).isEqualTo(401);
    }

    @Test
    @SuppressWarnings("unchecked")
    void stepUpEnforceIfConfiguredShouldFollowDynamicFlag() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(cfg.getBoolean("security.step_up.enabled")).thenReturn(true);

        StepUpAuthService stepUp = new StepUpAuthService(redis, cfg, null, null, null, null);

        when(cfg.getBoolean("security.stepup.enforce_high_risk")).thenReturn(false);
        stepUp.enforceIfConfigured(1L); // no exception

        when(cfg.getBoolean("security.stepup.enforce_high_risk")).thenReturn(true);
        when(ops.get("fs:stepup:1")).thenReturn(null);
        assertThatThrownBy(() -> stepUp.enforceIfConfigured(1L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.STEP_UP_REQUIRED);
    }
}
