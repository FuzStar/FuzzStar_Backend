package com.fuzstar.backend.developer;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.developer.controller.OpenApiController;
import com.fuzstar.backend.developer.mapper.DeveloperWebhookDeliveryMapper;
import com.fuzstar.backend.developer.model.DeveloperApiKey;
import com.fuzstar.backend.developer.model.DeveloperApp;
import com.fuzstar.backend.developer.service.DeveloperApiKeyRateLimiter;
import com.fuzstar.backend.developer.service.DeveloperPortalService;
import com.fuzstar.backend.developer.service.DeveloperWebhookService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class DeveloperWebhookAndRateLimitTest {

    @Test
    void perApiKeyRateLimiterShouldEnforceQuotaAndReturnRemaining() {
        DeveloperApiKeyRateLimiter limiter = new DeveloperApiKeyRateLimiter();
        var r1 = limiter.consume(42L, 2);
        assertThat(r1.limit()).isEqualTo(2);
        assertThat(r1.remaining()).isEqualTo(1);

        var r2 = limiter.consume(42L, 2);
        assertThat(r2.remaining()).isEqualTo(0);

        assertThatThrownBy(() -> limiter.consume(42L, 2))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.RATE_LIMITED);
    }

    @Test
    void developerWebhookServiceShouldEnforceFeatureFlagAndSsrfGuard() {
        DeveloperWebhookDeliveryMapper mapper = mock(DeveloperWebhookDeliveryMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        DeveloperWebhookService svc = new DeveloperWebhookService(mapper, cfg, JsonMapper.builder().build());

        DeveloperApp app = new DeveloperApp();
        app.setId(1L);
        app.setWebhookUrl("http://127.0.0.1:9999/hook");
        app.setWebhookSecret("secret");

        when(cfg.getBoolean("developer.webhook.enabled")).thenReturn(false);
        assertThatThrownBy(() -> svc.dispatchToApp(app, "ping", Map.of()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FEATURE_DISABLED);

        when(cfg.getBoolean("developer.webhook.enabled")).thenReturn(true);
        assertThatThrownBy(() -> svc.dispatchToApp(app, "ping", Map.of()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void openApiFursonaShouldHideNonPublicCharacters() {
        DeveloperPortalService portal = mock(DeveloperPortalService.class);
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        FursonaMapper fursonaMapper = mock(FursonaMapper.class);
        ConventionMapper conventionMapper = mock(ConventionMapper.class);

        DeveloperApiKey key = new DeveloperApiKey();
        key.setId(10L);
        key.setRateLimitPerMin(60);
        when(portal.authenticateApiKey("fs_live_ok", "read:fursonas")).thenReturn(key);

        Fursona priv = new Fursona();
        priv.setId(55L);
        priv.setVisibility("PRIVATE");
        when(fursonaMapper.selectById(55L)).thenReturn(priv);

        com.fuzstar.backend.developer.service.OpenApiService openApiService =
                new com.fuzstar.backend.developer.service.OpenApiService(portal, artworkMapper, fursonaMapper, conventionMapper);
        OpenApiController controller = new OpenApiController(openApiService);
        assertThatThrownBy(() -> controller.fursona("fs_live_ok", 55L, new MockHttpServletResponse()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.NOT_FOUND);
    }
}
