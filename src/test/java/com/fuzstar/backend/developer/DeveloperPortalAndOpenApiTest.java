package com.fuzstar.backend.developer;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.developer.mapper.DeveloperApiKeyMapper;
import com.fuzstar.backend.developer.mapper.DeveloperAppMapper;
import com.fuzstar.backend.developer.model.DeveloperApiKey;
import com.fuzstar.backend.developer.model.DeveloperApp;
import com.fuzstar.backend.developer.service.DeveloperPortalService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DeveloperPortalAndOpenApiTest {

    @Test
    void createAppIssueKeyAndAuthenticateShouldEnforceScopesAndHttps() {
        DeveloperAppMapper appMapper = mock(DeveloperAppMapper.class);
        DeveloperApiKeyMapper keyMapper = mock(DeveloperApiKeyMapper.class);
        RegisteredClientRepository repo = mock(RegisteredClientRepository.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        AuditLogService audit = mock(AuditLogService.class);

        when(cfg.getBoolean("developer.portal.enabled")).thenReturn(true);
        when(cfg.getInt("developer.max_apps_per_user")).thenReturn(5);
        when(cfg.getInt("developer.max_keys_per_app")).thenReturn(5);
        when(cfg.getCsvList("developer.allowed_oauth_scopes")).thenReturn(List.of("openid", "profile"));
        when(cfg.getCsvList("developer.allowed_api_scopes")).thenReturn(List.of("read:artworks", "read:fursonas"));
        when(appMapper.selectCount(any())).thenReturn(0L);
        when(keyMapper.selectCount(any())).thenReturn(0L);

        DeveloperPortalService svc = new DeveloperPortalService(
                appMapper, keyMapper, repo, new BCryptPasswordEncoder(), cfg, audit);

        // Reject insecure non-localhost HTTP redirectUri
        assertThatThrownBy(() -> svc.createApp(1L, "BadApp", "", "", List.of("http://evil.example/cb"),
                List.of("openid"), "PUBLIC_SPA", ""))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        Map<String, Object> created = svc.createApp(1L, "MyApp", "desc", "https://app.example",
                List.of("https://app.example/callback"), List.of("openid", "profile"), "CONFIDENTIAL_SERVER", "");
        assertThat(created.get("oauthClientSecretOnce")).isNotNull();
        verify(repo).save(any());

        DeveloperApp app = (DeveloperApp) created.get("app");
        app.setId(99L);
        when(appMapper.selectById(99L)).thenReturn(app);

        Map<String, Object> issued = svc.issueApiKey(99L, 1L, "prod-key", List.of("read:artworks"), 30);
        String rawKey = String.valueOf(issued.get("apiKeyOnce"));
        assertThat(rawKey).startsWith("fs_live_");

        DeveloperApiKey stored = new DeveloperApiKey();
        stored.setId(10L);
        stored.setAppId(99L);
        stored.setOwnerUserId(1L);
        stored.setScopes(List.of("read:artworks"));
        stored.setRevoked(false);
        stored.setExpiresAt(OffsetDateTime.now().plusDays(10));
        when(keyMapper.selectOne(any())).thenReturn(stored);

        assertThat(svc.authenticateApiKey(rawKey, "read:artworks")).isNotNull();
        assertThatThrownBy(() -> svc.authenticateApiKey(rawKey, "read:fursonas"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
    }
}
