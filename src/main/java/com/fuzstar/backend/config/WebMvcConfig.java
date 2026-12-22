package com.fuzstar.backend.config;

import com.fuzstar.backend.common.feature.FeatureAndPenaltyInterceptor;
import com.fuzstar.backend.common.ratelimit.DynamicRateLimitInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final DynamicRateLimitInterceptor rateLimitInterceptor;
    private final FeatureAndPenaltyInterceptor featureAndPenaltyInterceptor;

    public WebMvcConfig(DynamicRateLimitInterceptor rateLimitInterceptor,
                        FeatureAndPenaltyInterceptor featureAndPenaltyInterceptor) {
        this.rateLimitInterceptor = rateLimitInterceptor;
        this.featureAndPenaltyInterceptor = featureAndPenaltyInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/api/**");
        registry.addInterceptor(featureAndPenaltyInterceptor).addPathPatterns("/api/**");
    }
}
