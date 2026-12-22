package com.fuzstar.backend.common.web;

import com.fuzstar.backend.config.SecurityProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/**
 * Enterprise response tamper protection (PR4):
 * signs JSON /api/** responses with HMAC-SHA256 over method, URI, trace id and raw body.
 * Clients/BFF verify X-FuzzStar-Signature: v1=<hex>. Blank key disables signing for local dev.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class ResponseIntegrityFilter extends OncePerRequestFilter {
    public static final String SIGNATURE_HEADER = "X-FuzzStar-Signature";

    private final SecurityProperties props;

    public ResponseIntegrityFilter(SecurityProperties props) {
        this.props = props;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String key = props.getIntegrityKey();
        String path = request.getRequestURI();
        if (key == null || key.isBlank() || path == null || !path.startsWith("/api/")) {
            filterChain.doFilter(request, response);
            return;
        }
        ContentCachingResponseWrapper wrapped = new ContentCachingResponseWrapper(response);
        filterChain.doFilter(request, wrapped);
        try {
            String contentType = wrapped.getContentType();
            if (contentType != null && contentType.toLowerCase().contains("application/json")) {
                String traceId = response.getHeader(TraceIdFilter.HEADER);
                if (traceId == null) traceId = MDC.get(TraceIdFilter.MDC_KEY);
                byte[] body = wrapped.getContentAsByteArray();
                String canonical = request.getMethod() + "\n" + path + "\n"
                        + (traceId == null ? "" : traceId) + "\n";
                String signature = sign(key, canonical, body);
                wrapped.setHeader(SIGNATURE_HEADER, "v1=" + signature);
                wrapped.setHeader("X-FuzzStar-Signature-Alg", "HMAC-SHA256");
            }
        } finally {
            wrapped.copyBodyToResponse();
        }
    }

    public static String sign(String key, String canonicalPrefix, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update(canonicalPrefix.getBytes(StandardCharsets.UTF_8));
            if (body != null) mac.update(body);
            return HexFormat.of().formatHex(mac.doFinal());
        } catch (Exception e) {
            throw new IllegalStateException("Unable to sign response", e);
        }
    }
}
