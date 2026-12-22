package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.security.idp.JwkKeyManager;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class JwtTokenServiceTest {

    private ECKey ecKey;
    private JwkKeyManager keyManager;
    private DynamicConfigService configService;
    private BootstrapProperties bootstrapProps;
    private StringRedisTemplate redis;
    private JwtTokenService service;

    @BeforeEach
    void setUp() throws Exception {
        ecKey = new ECKeyGenerator(Curve.P_256)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.ES256)
                .keyID("fs-test-kid-1")
                .generate();
        keyManager = mock(JwkKeyManager.class);
        when(keyManager.getActiveSigningKey()).thenReturn(ecKey);
        when(keyManager.getVerificationKey("fs-test-kid-1")).thenReturn(ecKey);

        configService = mock(DynamicConfigService.class);
        when(configService.getLong("auth.jwt.access_ttl_seconds")).thenReturn(900L);
        when(configService.getString("auth.jwt.audience")).thenReturn("fuzzstar-api");

        bootstrapProps = new BootstrapProperties();
        bootstrapProps.setIssuerUri("http://localhost:8080");

        redis = mock(StringRedisTemplate.class);
        when(redis.hasKey(anyString())).thenReturn(false);

        service = new JwtTokenService(keyManager, configService, bootstrapProps, redis);
    }

    @Test
    void shouldSignAndVerifyValidEs256AccessToken() {
        User user = new User();
        user.setId(101L);
        user.setUsername("fox_user");
        user.setRole("USER");
        user.setSecurityVersion(3);

        JwtTokenService.IssuedAccessToken issued = service.issueAccessToken(user);
        AuthPrincipal principal = service.verifyAccessToken(issued.token());

        assertThat(principal.userId()).isEqualTo(101L);
        assertThat(principal.username()).isEqualTo("fox_user");
        assertThat(principal.role()).isEqualTo("USER");
        assertThat(principal.securityVersion()).isEqualTo(3);
        assertThat(principal.jti()).isEqualTo(issued.jti());
    }

    @Test
    void shouldRejectUnsignedAlgNoneToken() {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("http://localhost:8080")
                .audience("fuzzstar-api")
                .subject("101")
                .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                .claim("token_type", "access")
                .build();
        String plain = new PlainJWT(claims).serialize();

        assertThatThrownBy(() -> service.verifyAccessToken(plain))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    @Test
    void shouldRejectTamperedSignature() throws Exception {
        ECKey attackerKey = new ECKeyGenerator(Curve.P_256)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.ES256)
                .keyID("fs-test-kid-1")
                .generate();

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer("http://localhost:8080")
                .audience("fuzzstar-api")
                .subject("101")
                .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                .jwtID("jti-1")
                .claim("token_type", "access")
                .claim("username", "admin")
                .claim("role", "ADMIN")
                .claim("ver", 1)
                .build();
        SignedJWT forged = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("fs-test-kid-1").build(), claims);
        forged.sign(new ECDSASigner(attackerKey));

        assertThatThrownBy(() -> service.verifyAccessToken(forged.serialize()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    @Test
    void shouldRejectWrongAudienceAndRevokedJti() throws Exception {
        JWTClaimsSet badAud = new JWTClaimsSet.Builder()
                .issuer("http://localhost:8080")
                .audience("other-api")
                .subject("101")
                .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                .jwtID("jti-bad-aud")
                .claim("token_type", "access")
                .claim("username", "fox")
                .claim("role", "USER")
                .claim("ver", 1)
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("fs-test-kid-1").build(), badAud);
        jwt.sign(new ECDSASigner(ecKey));

        assertThatThrownBy(() -> service.verifyAccessToken(jwt.serialize()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_INVALID);

        // Revoked JTI check
        User user = new User();
        user.setId(101L);
        user.setUsername("fox_user");
        user.setRole("USER");
        user.setSecurityVersion(1);
        JwtTokenService.IssuedAccessToken issued = service.issueAccessToken(user);
        when(redis.hasKey("fs:jwt:bl:" + issued.jti())).thenReturn(true);

        assertThatThrownBy(() -> service.verifyAccessToken(issued.token()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    @SuppressWarnings("unchecked")
    @Test
    void shouldBlacklistJtiInRedis() {
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        service.revokeJti("abc-123", Duration.ofMinutes(10));
        verify(valueOps).set("fs:jwt:bl:abc-123", "1", Duration.ofMinutes(10));
    }
}
