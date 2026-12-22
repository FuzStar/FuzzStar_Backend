package com.fuzstar.backend.common.web;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Adds baseline HTTP hardening headers and anti-AI scraping directives on API responses.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    private final DynamicConfigService configService;

    @Autowired
    public SecurityHeadersFilter(@Autowired(required = false) DynamicConfigService configService) {
        this.configService = configService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
        response.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
        String uri = request.getRequestURI();
        if (uri != null && uri.startsWith("/api/")) {
            response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
            boolean noAi = true;
            if (configService != null) {
                try {
                    noAi = configService.getBoolean("security.headers.no_ai_robots");
                } catch (Exception ignored) {
                    noAi = true;
                }
            }
            if (noAi) {
                response.setHeader("X-Robots-Tag", "noai, noimageai");
            }
        }
        filterChain.doFilter(request, response);
    }
}
