package com.fuzstar.backend.common.security;

import com.fuzstar.backend.config.SecurityProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    @Test
    void shouldIgnoreSpoofedXffWhenPeerIsNotTrustedProxy() {
        SecurityProperties props = new SecurityProperties();
        ClientIpResolver resolver = new ClientIpResolver(props);
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("203.0.113.9");
        req.addHeader("X-Forwarded-For", "1.1.1.1, 2.2.2.2");
        assertThat(resolver.resolve(req)).isEqualTo("203.0.113.9");
    }

    @Test
    void shouldHonorXffOnlyFromTrustedCidrAndSkipTrustedHops() {
        SecurityProperties props = new SecurityProperties();
        props.setTrustedProxies("10.0.0.0/8,192.168.1.0/24");
        ClientIpResolver resolver = new ClientIpResolver(props);
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.1.2.3");
        req.addHeader("X-Forwarded-For", "198.51.100.7, 192.168.1.9, 10.1.2.3");
        assertThat(resolver.resolve(req)).isEqualTo("198.51.100.7");

        MockHttpServletRequest spoof = new MockHttpServletRequest();
        spoof.setRemoteAddr("10.1.2.3");
        spoof.addHeader("X-Forwarded-For", "not-an-ip");
        assertThat(resolver.resolve(spoof)).isEqualTo("10.1.2.3");
    }
}
