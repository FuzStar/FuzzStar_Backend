package com.fuzstar.backend.security.webauthn;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.security.auth.AuthService;
import com.fuzstar.backend.security.auth.JwtTokenService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import com.fuzstar.backend.security.webauthn.mapper.UserWebauthnCredentialMapper;
import com.fuzstar.backend.security.webauthn.model.UserWebauthnCredential;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WebAuthnServiceTest {

    @SuppressWarnings("unchecked")
    @Test
    void es256PasskeyRegistrationAssertionAndReplayGuardShouldWork() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp = kpg.generateKeyPair();
        String spkiB64 = Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());

        UserWebauthnCredentialMapper credMapper = mock(UserWebauthnCredentialMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        JwtTokenService jwt = mock(JwtTokenService.class);
        RefreshTokenService rt = mock(RefreshTokenService.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(cfg.getBoolean("feature.passkey.enabled")).thenReturn(true);
        when(cfg.getInt("auth.webauthn.challenge_ttl_seconds")).thenReturn(300);
        when(cfg.getString("auth.webauthn.rp_id")).thenReturn("localhost");
        when(cfg.getString("auth.webauthn.rp_name")).thenReturn("FuzzStar");

        WebAuthnService svc = new WebAuthnService(credMapper, userMapper, redis, cfg, jwt, rt, null, JsonMapper.builder().build());

        Map<String, Object> regOpts = svc.createRegistrationOptions(7L, "fox");
        String chal = String.valueOf(regOpts.get("challenge"));
        when(valueOps.get("fs:wa:reg:7")).thenReturn(chal);
        UserWebauthnCredential saved = svc.verifyAndStoreRegistration(7L, chal, "cred-1", spkiB64, "ES256", "Key1");
        assertThat(saved.getAlgorithm()).isEqualTo("ES256");

        // Build signed assertion
        byte[] clientData = ("{\"challenge\":\"" + chal + "\"}").getBytes(StandardCharsets.UTF_8);
        byte[] authData = new byte[]{1, 2, 3, 4};
        byte[] clientHash = MessageDigest.getInstance("SHA-256").digest(clientData);
        byte[] payload = new byte[authData.length + clientHash.length];
        System.arraycopy(authData, 0, payload, 0, authData.length);
        System.arraycopy(clientHash, 0, payload, authData.length, clientHash.length);

        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(kp.getPrivate());
        signer.update(payload);
        String sigB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign());
        String cdB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(clientData);
        String adB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(authData);

        when(credMapper.selectOne(any())).thenReturn(saved);
        when(redis.hasKey(startsWith("fs:wa:login:"))).thenReturn(true);
        User u = new User();
        u.setId(7L); u.setUsername("fox"); u.setRole("USER"); u.setStatus("ACTIVE");
        when(userMapper.selectById(7L)).thenReturn(u);
        when(jwt.issueAccessToken(u)).thenReturn(new JwtTokenService.IssuedAccessToken("at", "jti", Instant.now().plusSeconds(60)));
        when(rt.issueNewFamily(eq(7L), anyString(), any())).thenReturn(
                new RefreshTokenService.IssuedRefreshToken("rt", "fam", Instant.now().plusSeconds(600)));

        AuthService.TokenPairResponse pair = svc.verifyLoginAssertion("cred-1", cdB64, adB64, sigB64, 1L, "Browser");
        assertThat(pair.accessToken()).isEqualTo("at");
        assertThat(saved.getSignCount()).isEqualTo(1L);

        // Regressing signCount must be rejected as potential clone/replay
        assertThatThrownBy(() -> svc.verifyLoginAssertion("cred-1", cdB64, adB64, sigB64, 1L, "Browser"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TOKEN_REUSE_DETECTED);
    }
}
