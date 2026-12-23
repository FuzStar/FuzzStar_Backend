package com.fuzstar.backend.config;

import com.fuzstar.backend.common.feature.FeatureAndPenaltyInterceptor;
import com.fuzstar.backend.common.ratelimit.DynamicRateLimitInterceptor;
import com.fuzstar.backend.common.web.ReadOnlyModeInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final DynamicRateLimitInterceptor rateLimitInterceptor;
    private final FeatureAndPenaltyInterceptor featureAndPenaltyInterceptor;
    private final ReadOnlyModeInterceptor readOnlyModeInterceptor;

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
        registry.addInterceptor(featureAndPenaltyInterceptor).addPathPatterns("/api/**");
    }
}
