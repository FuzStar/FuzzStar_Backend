package com.fuzstar.backend.common.ratelimit;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.config.SecurityProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class DynamicRateLimitInterceptorTest {

    static class DummyController {
        @RateLimit(configKey = "test.limit", scope = RateLimit.Scope.IP)
        public void endpoint() { }
    }

    @Test
    void untrustedPeerCannotBypassRateLimitBySpoofingXff() throws Exception {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getInt("test.limit")).thenReturn(1);
        ClientIpResolver resolver = new ClientIpResolver(new SecurityProperties());
        DynamicRateLimitInterceptor intc = new DynamicRateLimitInterceptor(cfg, resolver);
        HandlerMethod hm = new HandlerMethod(new DummyController(), DummyController.class.getMethod("endpoint"));

        MockHttpServletRequest r1 = new MockHttpServletRequest("POST", "/api/v1/test");
        r1.setRemoteAddr("203.0.113.5");
        r1.addHeader("X-Forwarded-For", "198.51.100.1");
        assertThat(intc.preHandle(r1, new MockHttpServletResponse(), hm)).isTrue();

        MockHttpServletRequest r2 = new MockHttpServletRequest("POST", "/api/v1/test");
        r2.setRemoteAddr("203.0.113.5");
        r2.addHeader("X-Forwarded-For", "198.51.100.2");
        assertThatThrownBy(() -> intc.preHandle(r2, new MockHttpServletResponse(), hm))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.RATE_LIMITED);
    }

    @Test
    void trustedProxyCanUseXffToIdentifyDistinctClients() throws Exception {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getInt("test.limit")).thenReturn(1);
        SecurityProperties props = new SecurityProperties();
        props.setTrustedProxies("10.0.0.0/8");
        DynamicRateLimitInterceptor intc = new DynamicRateLimitInterceptor(cfg, new ClientIpResolver(props));
        HandlerMethod hm = new HandlerMethod(new DummyController(), DummyController.class.getMethod("endpoint"));

        MockHttpServletRequest r1 = new MockHttpServletRequest("POST", "/api/v1/test");
        r1.setRemoteAddr("10.0.0.2");
        r1.addHeader("X-Forwarded-For", "198.51.100.1");
        MockHttpServletRequest r2 = new MockHttpServletRequest("POST", "/api/v1/test");
        r2.setRemoteAddr("10.0.0.2");
        r2.addHeader("X-Forwarded-For", "198.51.100.2");
        assertThat(intc.preHandle(r1, new MockHttpServletResponse(), hm)).isTrue();
        assertThat(intc.preHandle(r2, new MockHttpServletResponse(), hm)).isTrue();
    }
}
