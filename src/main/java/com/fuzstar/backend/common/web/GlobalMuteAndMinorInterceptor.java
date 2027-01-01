package com.fuzstar.backend.common.web;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.time.AppTimeService;
import com.fuzstar.backend.compliance.age.service.MinorProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.penalty.PenaltyGuardService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/**
 * Global safety net enforcing MUTE penalties on mutating requests and optional minor curfew checks.
 */
@Component
public class GlobalMuteAndMinorInterceptor implements HandlerInterceptor {
    private static final Set<String> MUTATING = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final DynamicConfigService configService;
    private final AppTimeService appTimeService;
    private final PenaltyGuardService penaltyGuardService;
    private final MinorProtectionService minorProtectionService;

    public GlobalMuteAndMinorInterceptor(DynamicConfigService configService,
                                         AppTimeService appTimeService,
                                         PenaltyGuardService penaltyGuardService,
                                         MinorProtectionService minorProtectionService) {
        this.configService = configService;
        this.appTimeService = appTimeService;
        this.penaltyGuardService = penaltyGuardService;
        this.minorProtectionService = minorProtectionService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String uri = request.getRequestURI();
        if (uri == null || isExempt(uri)) {
            return true;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthPrincipal principal)) {
            return true;
        }
        Long userId = principal.userId();

        if (MUTATING.contains(request.getMethod())
                && penaltyGuardService != null
                && safeFlag("feature.global_mute_guard.enabled")) {
            penaltyGuardService.assertNotMuted(userId);
        }

        if (minorProtectionService != null
                && safeFlag("compliance.minor.enforce_interceptor")
                && minorProtectionService.isCurfewActive(userId, appTimeService.businessNowTime())) {
            throw new BusinessException(ErrorCode.AGE_RESTRICTED, "Minor curfew is active");
        }
        return true;
    }

    private boolean isExempt(String uri) {
        return uri.startsWith("/api/v1/auth")
                || uri.startsWith("/api/v1/penalties")
                || uri.startsWith("/api/v1/account/deletion")
                || uri.startsWith("/api/v1/compliance")
                || uri.startsWith("/api/v1/admin");
    }

    private boolean safeFlag(String key) {
        try {
            return configService.getBoolean(key);
        } catch (Exception e) {
            return false;
        }
    }
}
