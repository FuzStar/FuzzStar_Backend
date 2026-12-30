package com.fuzstar.backend.security.stepup;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;
import java.util.Set;

/**
 * Configurable TOTP-only step-up guard for high-risk administrative endpoints.
 * Controlled dynamically via:
 * - security.admin.require_totp (default false)
 * - security.admin.require_totp_for_writes_only (default true)
 * - security.admin.require_totp_for_prefixes (CSV URL prefixes)
 */
@Component
public class AdminTotpStepUpInterceptor implements HandlerInterceptor {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final DynamicConfigService configService;
    private final StepUpAuthService stepUpAuthService;

    public AdminTotpStepUpInterceptor(DynamicConfigService configService,
                                      StepUpAuthService stepUpAuthService) {
        this.configService = configService;
        this.stepUpAuthService = stepUpAuthService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!configService.getBoolean("security.admin.require_totp")) {
            return true;
        }
        String uri = request.getRequestURI();
        if (uri == null || !uri.startsWith("/api/v1/admin")) {
            return true;
        }
        if (configService.getBoolean("security.admin.require_totp_for_writes_only")
                && SAFE_METHODS.contains(request.getMethod())) {
            return true;
        }
        List<String> prefixes = configService.getCsvList("security.admin.require_totp_for_prefixes");
        if (prefixes == null || prefixes.isEmpty()) {
            return true;
        }
        boolean matched = prefixes.stream()
                .map(String::trim)
                .filter(p -> !p.isEmpty())
                .anyMatch(uri::startsWith);
        if (!matched) {
            return true;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthPrincipal principal) {
            stepUpAuthService.requireTotpStepUp(principal.userId());
        }
        return true;
    }
}
