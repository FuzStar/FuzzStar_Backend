package com.fuzstar.backend.common.web;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Emergency kill-switch interceptor: when {@code security.readonly_mode.enabled} is true,
 * rejects non-admin mutating requests while keeping auth/legal/account-deletion flows reachable.
 */
@Component
public class ReadOnlyModeInterceptor implements HandlerInterceptor {
    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final List<String> ALLOWED_PREFIXES = List.of(
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout",
            "/api/v1/compliance/legal",
            "/api/v1/account/deletion"
    );

    private final DynamicConfigService configService;

    public ReadOnlyModeInterceptor(DynamicConfigService configService) {
        this.configService = configService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!configService.getBoolean("security.readonly_mode.enabled")) {
            return true;
        }
        String method = request.getMethod() == null ? "" : request.getMethod().toUpperCase(Locale.ROOT);
        if (!WRITE_METHODS.contains(method)) {
            return true;
        }
        String path = request.getRequestURI() == null ? "" : request.getRequestURI();
        for (String prefix : ALLOWED_PREFIXES) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof AuthPrincipal principal) {
            if ("ADMIN".equalsIgnoreCase(principal.role())) {
                return true;
            }
        }
        String msg = configService.getString("security.readonly_mode.message");
        if (msg == null || msg.isBlank()) {
            msg = ErrorCode.READ_ONLY_MODE.getDefaultMessage();
        }
        throw new BusinessException(ErrorCode.READ_ONLY_MODE, msg);
    }
}
