package com.fuzstar.backend.security;

import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.config.SecurityProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.configcenter.SystemConfig;
import com.fuzstar.backend.configcenter.mapper.SystemConfigMapper;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.RefreshCookieCipher;
import com.fuzstar.backend.security.idp.OidcClientAdminController;
import com.fuzstar.backend.security.mfa.TotpSecretCipher;
import com.fuzstar.backend.security.stepup.StepUpAuthService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class KeyRotationAndHardeningTest {

    @Test
    void refreshCookieCipherShouldDecryptEnvelopeFromPreviousKey() {
        SecurityProperties oldSec = new SecurityProperties();
        oldSec.setCookieEncryptionKey("old-cookie-secret-key-0001");
        BootstrapProperties boot = new BootstrapProperties();
        boot.setJwkMasterKey("jwk-key-1");
        RefreshCookieCipher oldCipher = new RefreshCookieCipher(oldSec, boot);
        String oldEnvelope = oldCipher.encrypt("rt-token-value");

        SecurityProperties newSec = new SecurityProperties();
        newSec.setCookieEncryptionKey("new-cookie-secret-key-0002");
        newSec.setCookieEncryptionPreviousKey("old-cookie-secret-key-0001");
        RefreshCookieCipher newCipher = new RefreshCookieCipher(newSec, boot);

        assertThat(newCipher.decrypt(oldEnvelope)).isEqualTo("rt-token-value");
    }

    @Test
    void totpSecretCipherShouldDecryptSecretFromPreviousMasterKey() {
        BootstrapProperties oldBoot = new BootstrapProperties();
        oldBoot.setJwkMasterKey("old-master-key-0000000000000001");
        String enc = new TotpSecretCipher(oldBoot).encrypt("JBSWY3DPEHPK3PXP");

        BootstrapProperties newBoot = new BootstrapProperties();
        newBoot.setJwkMasterKey("new-master-key-0000000000000002");
        newBoot.setJwkMasterPreviousKey("old-master-key-0000000000000001");
        assertThat(new TotpSecretCipher(newBoot).decrypt(enc)).isEqualTo("JBSWY3DPEHPK3PXP");
    }

    @SuppressWarnings("unchecked")
    @Test
    void dynamicConfigServiceShouldRedactSensitiveKeysInAuditLog() {
        SystemConfigMapper mapper = mock(SystemConfigMapper.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        AuditLogService audit = mock(AuditLogService.class);
        SystemConfig cfg = new SystemConfig();
        cfg.setConfigKey("ops.webhook.secret_key");
        cfg.setConfigValue("old-secret");
        cfg.setValueType("STRING");
        when(mapper.selectById("ops.webhook.secret_key")).thenReturn(cfg);

        DynamicConfigService svc = new DynamicConfigService(mapper, redis, audit);
        svc.updateConfig("ops.webhook.secret_key", "new-secret", 1L);

        ArgumentCaptor<Map<String, Object>> cap = ArgumentCaptor.forClass(Map.class);
        verify(audit).record(eq(1L), eq("CONFIG_UPDATED"), eq("SYSTEM_CONFIG"),
                eq("ops.webhook.secret_key"), cap.capture(), isNull());
        assertThat(cap.getValue().get("oldValue")).isEqualTo("***REDACTED***");
        assertThat(cap.getValue().get("newValue")).isEqualTo("***REDACTED***");
    }

    @Test
    void oidcClientAdminShouldRejectNonLocalhostHttpRedirectUri() {
        RegisteredClientRepository repo = mock(RegisteredClientRepository.class);
        OidcClientAdminController ctrl = new OidcClientAdminController(
                repo, mock(PasswordEncoder.class), mock(StepUpAuthService.class));
        assertThatThrownBy(() -> ctrl.register(new OidcClientAdminController.RegisterClientRequest(
                "cli-1", "Bad App", null, List.of("http://evil.example.com/cb"), List.of("openid"))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("HTTPS");
    }
}
