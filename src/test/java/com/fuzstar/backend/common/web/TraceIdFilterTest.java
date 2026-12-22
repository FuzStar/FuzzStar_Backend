package com.fuzstar.backend.common.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class TraceIdFilterTest {

    @AfterEach
    void clearMdc() { MDC.clear(); }

    @Test
    void shouldPreserveSafeTraceIdAndReplaceUnsafeOne() throws Exception {
        TraceIdFilter filter = new TraceIdFilter();
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/fursonas");
        req.addHeader(TraceIdFilter.HEADER, "safe-trace_1234");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, (r, s) -> { });
        assertThat(res.getHeader(TraceIdFilter.HEADER)).isEqualTo("safe-trace_1234");
        assertThat(MDC.get(TraceIdFilter.MDC_KEY)).isNull();

        MockHttpServletRequest bad = new MockHttpServletRequest("GET", "/api/v1/fursonas");
        bad.addHeader(TraceIdFilter.HEADER, "<script>bad");
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        filter.doFilter(bad, res2, (r, s) -> { });
        assertThat(res2.getHeader(TraceIdFilter.HEADER)).matches("[0-9a-f]{32}");
    }
}
