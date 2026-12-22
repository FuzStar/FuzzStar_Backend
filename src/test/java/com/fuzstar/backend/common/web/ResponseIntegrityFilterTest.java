package com.fuzstar.backend.common.web;

import com.fuzstar.backend.config.SecurityProperties;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class ResponseIntegrityFilterTest {

    @Test
    void shouldSignJsonApiResponseDeterministically() throws Exception {
        SecurityProperties props = new SecurityProperties();
        props.setIntegrityKey("unit-test-hmac-key");
        ResponseIntegrityFilter filter = new ResponseIntegrityFilter(props);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/fursonas");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MDC.put(TraceIdFilter.MDC_KEY, "trace-12345678");
        FilterChain chain = (request, response) -> {
            response.setContentType("application/json");
            response.getWriter().write("{\"ok\":true}");
        };
        try {
            filter.doFilter(req, res, chain);
        } finally {
            MDC.clear();
        }
        String sig = res.getHeader(ResponseIntegrityFilter.SIGNATURE_HEADER);
        assertThat(sig).startsWith("v1=").hasSize(67);
        assertThat(res.getHeader("X-FuzzStar-Signature-Alg")).isEqualTo("HMAC-SHA256");
        assertThat(res.getContentAsString()).isEqualTo("{\"ok\":true}");
        String expected = "v1=" + ResponseIntegrityFilter.sign("unit-test-hmac-key",
                "GET\n/api/v1/fursonas\ntrace-12345678\n", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
        assertThat(sig).isEqualTo(expected);
    }

    @Test
    void shouldSkipSigningWhenDisabledOrNonApiPath() throws Exception {
        SecurityProperties disabled = new SecurityProperties();
        ResponseIntegrityFilter filter = new ResponseIntegrityFilter(disabled);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/fursonas");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, (r, s) -> {
            s.setContentType("application/json");
            s.getWriter().write("{}");
        });
        assertThat(res.getHeader(ResponseIntegrityFilter.SIGNATURE_HEADER)).isNull();

        SecurityProperties enabled = new SecurityProperties();
        enabled.setIntegrityKey("k");
        ResponseIntegrityFilter filter2 = new ResponseIntegrityFilter(enabled);
        MockHttpServletRequest req2 = new MockHttpServletRequest("GET", "/actuator/health");
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        filter2.doFilter(req2, res2, (r, s) -> {
            s.setContentType("application/json");
            s.getWriter().write("{}");
        });
        assertThat(res2.getHeader(ResponseIntegrityFilter.SIGNATURE_HEADER)).isNull();
    }

    @Test
    void signShouldBeSensitiveToBodyAndPrefix() {
        String a = ResponseIntegrityFilter.sign("k", "GET\n/api/x\n\n", "{\"a\":1}".getBytes(StandardCharsets.UTF_8));
        String b = ResponseIntegrityFilter.sign("k", "GET\n/api/x\n\n", "{\"a\":2}".getBytes(StandardCharsets.UTF_8));
        String c = ResponseIntegrityFilter.sign("k", "POST\n/api/x\n\n", "{\"a\":1}".getBytes(StandardCharsets.UTF_8));
        assertThat(a).hasSize(64).isNotEqualTo(b).isNotEqualTo(c);
    }
}
