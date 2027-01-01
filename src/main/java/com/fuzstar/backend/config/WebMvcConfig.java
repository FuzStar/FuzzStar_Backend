package com.fuzstar.backend.config;

import com.fuzstar.backend.common.feature.FeatureAndPenaltyInterceptor;
import com.fuzstar.backend.common.ratelimit.DynamicRateLimitInterceptor;
import com.fuzstar.backend.common.web.GlobalMuteAndMinorInterceptor;
import com.fuzstar.backend.common.web.ReadOnlyModeInterceptor;
import com.fuzstar.backend.risk.web.HighRiskEntryGuardInterceptor;
import com.fuzstar.backend.security.stepup.AdminTotpStepUpInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final DynamicRateLimitInterceptor rateLimitInterceptor;
    private final FeatureAndPenaltyInterceptor featureAndPenaltyInterceptor;
    private final ReadOnlyModeInterceptor readOnlyModeInterceptor;
    @Autowired(required = false)
    private GlobalMuteAndMinorInterceptor globalMuteAndMinorInterceptor;
    @Autowired(required = false)
    private AdminTotpStepUpInterceptor adminTotpStepUpInterceptor;
    @Autowired(required = false)
    private HighRiskEntryGuardInterceptor highRiskEntryGuardInterceptor;

    public WebMvcConfig(DynamicRateLimitInterceptor rateLimitInterceptor,
                        FeatureAndPenaltyInterceptor featureAndPenaltyInterceptor,
                        ReadOnlyModeInterceptor readOnlyModeInterceptor) {
        this.rateLimitInterceptor = rateLimitInterceptor;
        this.featureAndPenaltyInterceptor = featureAndPenaltyInterceptor;
        this.readOnlyModeInterceptor = readOnlyModeInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/api/**");
        registry.addInterceptor(readOnlyModeInterceptor).addPathPatterns("/api/**");
        if (highRiskEntryGuardInterceptor != null) {
            registry.addInterceptor(highRiskEntryGuardInterceptor).addPathPatterns("/api/v1/**");
        }
        if (globalMuteAndMinorInterceptor != null) {
            registry.addInterceptor(globalMuteAndMinorInterceptor).addPathPatterns("/api/**");
        }
        registry.addInterceptor(featureAndPenaltyInterceptor).addPathPatterns("/api/**");
        if (adminTotpStepUpInterceptor != null) {
            registry.addInterceptor(adminTotpStepUpInterceptor).addPathPatterns("/api/v1/admin/**");
        }
    }
}
