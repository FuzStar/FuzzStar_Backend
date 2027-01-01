package com.fuzstar.backend.risk.web;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.risk.service.RiskEngineService;
import com.fuzstar.backend.risk.service.RiskEngineService.RiskContext;
import com.fuzstar.backend.risk.service.RiskEngineService.RiskDecision;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.captcha.CaptchaService;
import com.fuzstar.backend.security.captcha.CaptchaService.CaptchaPayload;
import com.fuzstar.backend.security.captcha.CaptchaService.CaptchaResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;

/**
 * Weaves RiskEngineService and CaptchaService atomically into high-risk entry endpoints
 * without polluting thin controllers or risking two-step captcha token replay self-lock.
 */
@Component
public class HighRiskEntryGuardInterceptor implements HandlerInterceptor {

    private static final Map<String, String> POST_ROUTE_SCENES = Map.of(
            "/api/v1/auth/register", "REGISTER",
            "/api/v1/auth/login", "LOGIN",
            "/api/v1/auth/otp/send", "SEND_EMAIL_OTP",
            "/api/v1/account/phone/send-otp", "SEND_SMS_OTP",
            "/api/v1/auth/password/reset", "PASSWORD_RESET",
            "/api/v1/dm/leads", "DM_ICEBREAKER",
            "/api/v1/forum/topics", "FORUM_POST"
    );

    private final RiskEngineService riskEngineService;
    private final CaptchaService captchaService;
    private final ClientIpResolver ipResolver;

    public HighRiskEntryGuardInterceptor(RiskEngineService riskEngineService,
                                         CaptchaService captchaService,
                                         ClientIpResolver ipResolver) {
        this.riskEngineService = riskEngineService;
        this.captchaService = captchaService;
        this.ipResolver = ipResolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String scene = POST_ROUTE_SCENES.get(request.getRequestURI());
        if (scene == null) {
            return true;
        }

        Long userId = null;
        boolean isAdmin = false;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthPrincipal principal) {
            userId = principal.userId();
            isAdmin = "ADMIN".equalsIgnoreCase(principal.role());
        }
        String ip = ipResolver != null ? ipResolver.resolve(request) : request.getRemoteAddr();
        String deviceFp = request.getHeader("X-Device-Fingerprint");

        RiskDecision decision = riskEngineService.evaluate(
                new RiskContext(userId, isAdmin, scene, ip, deviceFp, "HTTP_ENTRY", request.getRequestURI()));
        if ("BLOCK".equals(decision.decision())) {
            throw new BusinessException(ErrorCode.RATE_LIMITED,
                    "Request blocked by risk policy (score=" + decision.score() + ")");
        }

        boolean riskChallenge = "CHALLENGE".equals(decision.decision());
        CaptchaPayload payload = extractCaptchaHeaders(request);
        CaptchaResult capRes = captchaService.verifyIfRequired(scene, payload, ip, riskChallenge);
        if (!capRes.passed()) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "Human verification required (" + capRes.provider() + ": " + capRes.reason() + ")");
        }
        return true;
    }

    private CaptchaPayload extractCaptchaHeaders(HttpServletRequest req) {
        String token = req.getHeader("X-Captcha-Token");
        String ticket = req.getHeader("X-Captcha-Ticket");
        String randstr = req.getHeader("X-Captcha-Randstr");
        String lot = req.getHeader("X-GeeTest-Lot-Number");
        String out = req.getHeader("X-GeeTest-Captcha-Output");
        String pass = req.getHeader("X-GeeTest-Pass-Token");
        String gen = req.getHeader("X-GeeTest-Gen-Time");
        if (token == null && ticket == null && lot == null) {
            return null;
        }
        return new CaptchaPayload(token, ticket, randstr, lot, out, pass, gen);
    }
}
