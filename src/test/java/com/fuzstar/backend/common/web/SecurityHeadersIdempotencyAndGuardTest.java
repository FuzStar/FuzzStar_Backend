package com.fuzstar.backend.common.web;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.config.ProductionSecretGuard;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.model.MediaAsset;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SecurityHeadersIdempotencyAndGuardTest {

    @Test
    void securityHeadersFilterShouldEmitHardeningAndNoAiHeaders() throws Exception {
        SecurityHeadersFilter filter = new SecurityHeadersFilter(null);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/artworks");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);
        assertThat(res.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(res.getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(res.getHeader("X-Robots-Tag")).isEqualTo("noai, noimageai");
        assertThat(res.getHeader("Content-Security-Policy")).contains("default-src 'none'");
        verify(chain).doFilter(req, res);
    }

    @SuppressWarnings("unchecked")
    @Test
    void idempotencyFilterShouldRejectDuplicateKeyWith409() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(cfg.getBoolean("security.idempotency.enabled")).thenReturn(true);
        when(cfg.getInt("security.idempotency.ttl_seconds")).thenReturn(300);
        when(valueOps.setIfAbsent(anyString(), eq("1"), any(java.time.Duration.class))).thenReturn(false);

        IdempotencyFilter filter = new IdempotencyFilter(redis, cfg);
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/artworks");
        req.addHeader("Idempotency-Key", "dup-key-123");
        MockHttpServletResponse res = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(req, res, chain);
        assertThat(res.getStatus()).isEqualTo(409);
        verifyNoInteractions(chain);
    }

    @Test
    void mediaOwnershipGuardShouldBlockCrossUserReference() {
        MediaAssetMapper mapper = mock(MediaAssetMapper.class);
        MediaAsset asset = new MediaAsset();
        asset.setId(5L);
        asset.setOwnerUserId(99L);
        when(mapper.selectById(5L)).thenReturn(asset);

        MediaOwnershipGuard guard = new MediaOwnershipGuard(mapper);
        guard.assertOwned(99L, 5L);
        assertThatThrownBy(() -> guard.assertOwned(1L, 5L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void productionSecretGuardShouldRejectDefaultDevKey() {
        Environment env = mock(Environment.class);
        when(env.getActiveProfiles()).thenReturn(new String[]{"prod"});
        BootstrapProperties props = new BootstrapProperties();
        props.setJwkMasterKey("dev-only-change-me-32-byte-secret!");

        ProductionSecretGuard guard = new ProductionSecretGuard(env, props);
        assertThatThrownBy(() -> guard.run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWK_MASTER_KEY");
    }
}
