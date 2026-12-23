package com.fuzstar.backend.common.web;

import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;

/**
 * Deduplicates mutating API requests carrying an Idempotency-Key header using Redis setIfAbsent.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class IdempotencyFilter extends OncePerRequestFilter {
    private static final String PREFIX = "fs:idem:";
    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH");

    private final StringRedisTemplate redis;
    private final DynamicConfigService configService;

    @Autowired
    public IdempotencyFilter(@Autowired(required = false) StringRedisTemplate redis,
                             @Autowired(required = false) DynamicConfigService configService) {
        this.redis = redis;
        this.configService = configService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (redis == null || configService == null
                || !MUTATING_METHODS.contains(request.getMethod())
                || !request.getRequestURI().startsWith("/api/v1/")) {
            filterChain.doFilter(request, response);
            return;
        }
        String idemKey = request.getHeader("Idempotency-Key");
        if (idemKey == null || idemKey.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }
        boolean enabled;
        int ttlSec;
        try {
            enabled = configService.getBoolean("security.idempotency.enabled");
            ttlSec = Math.max(10, configService.getInt("security.idempotency.ttl_seconds"));
        } catch (Exception e) {
            filterChain.doFilter(request, response);
            return;
        }
        if (!enabled) {
            filterChain.doFilter(request, response);
            return;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String actor = (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getName()))
                ? auth.getName() : "anon";
        String redisKey = PREFIX + HashUtils.sha256Hex(
                actor + ":" + request.getMethod() + ":" + request.getRequestURI() + ":" + idemKey.trim());
        Boolean acquired = redis.opsForValue().setIfAbsent(redisKey, "1", Duration.ofSeconds(ttlSec));
        if (!Boolean.TRUE.equals(acquired)) {
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"success\":false,\"code\":\"CONFLICT\",\"message\":\"Duplicate request (Idempotency-Key already used)\"}");
            return;
        }
        filterChain.doFilter(request, response);
        int status = response.getStatus();
        if (status >= 400 && status < 500) {
            redis.delete(redisKey);
        }
    }
}
