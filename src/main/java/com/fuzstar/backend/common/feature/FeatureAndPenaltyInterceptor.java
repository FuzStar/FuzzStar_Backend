package com.fuzstar.backend.common.feature;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.penalty.PenaltyGuardService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class FeatureAndPenaltyInterceptor implements HandlerInterceptor {

    private final DynamicConfigService configService;
    private final PenaltyGuardService penaltyGuardService;

    public FeatureAndPenaltyInterceptor(DynamicConfigService configService, PenaltyGuardService penaltyGuardService) {
        this.configService = configService;
        this.penaltyGuardService = penaltyGuardService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }
        RequireFeature rf = hm.getMethodAnnotation(RequireFeature.class);
        if (rf == null) {
            rf = hm.getBeanType().getAnnotation(RequireFeature.class);
        }
        if (rf == null) {
            return true;
        }
        if (!configService.getBoolean(rf.configKey())) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Feature disabled: " + rf.configKey());
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthPrincipal principal) {
            if (rf.blockWhenMuted()) {
                penaltyGuardService.assertNotMuted(principal.userId());
            }
            if (!rf.penaltyFeature().isBlank()) {
                penaltyGuardService.assertFeatureAllowed(principal.userId(), rf.penaltyFeature());
            }
        }
        return true;
    }
}
