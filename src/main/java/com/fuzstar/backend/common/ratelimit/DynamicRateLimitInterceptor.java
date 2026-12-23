package com.fuzstar.backend.common.ratelimit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class DynamicRateLimitInterceptor implements HandlerInterceptor {

    private final DynamicConfigService configService;
    private final ProxyManager<String> proxyManager;
    private final ClientIpResolver clientIpResolver;
    private final Cache<String, BucketEntry> localFallbackBuckets = Caffeine.newBuilder()
            .maximumSize(50_000)
            .expireAfterAccess(Duration.ofMinutes(10))
            .build();

    public DynamicRateLimitInterceptor(DynamicConfigService configService,
                                       ClientIpResolver clientIpResolver) {
        this(configService, null, clientIpResolver);
    }

    @Autowired
    public DynamicRateLimitInterceptor(DynamicConfigService configService,
                                       ObjectProvider<ProxyManager<String>> proxyManagerProvider,
                                       ClientIpResolver clientIpResolver) {
        this.configService = configService;
        this.proxyManager = proxyManagerProvider == null ? null : proxyManagerProvider.getIfAvailable();
        this.clientIpResolver = clientIpResolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }
        RateLimit rl = hm.getMethodAnnotation(RateLimit.class);
        if (rl == null) {
            rl = hm.getBeanType().getAnnotation(RateLimit.class);
        }
        if (rl == null) {
            return true;
        }
        int limitPerMinute = Math.max(1, configService.getInt(rl.configKey()));
        String subject = resolveSubject(request, rl.scope());
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String bucketPath = pattern != null ? pattern.toString() : request.getRequestURI();
        String key = "fs:rl:" + rl.configKey() + ":" + subject + ":" + bucketPath;

        Bucket bucket = resolveBucket(key, limitPerMinute);
        if (!bucket.tryConsume(1)) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, ErrorCode.RATE_LIMITED.getDefaultMessage());
        }
        return true;
    }

    private Bucket resolveBucket(String key, int limitPerMinute) {
        if (proxyManager != null) {
            BucketConfiguration config = BucketConfiguration.builder()
                    .addLimit(Bandwidth.builder()
                            .capacity(limitPerMinute)
                            .refillGreedy(limitPerMinute, Duration.ofMinutes(1))
                            .build())
                    .build();
            return proxyManager.builder().build(key, () -> config);
        }
        BucketEntry entry = localFallbackBuckets.asMap().compute(key, (k, existing) -> {
            if (existing == null || existing.limit != limitPerMinute) {
                Bandwidth bandwidth = Bandwidth.builder()
                        .capacity(limitPerMinute)
                        .refillGreedy(limitPerMinute, Duration.ofMinutes(1))
                        .build();
                return new BucketEntry(limitPerMinute, Bucket.builder().addLimit(bandwidth).build());
            }
            return existing;
        });
        return entry.bucket;
    }

    private String resolveSubject(HttpServletRequest request, RateLimit.Scope scope) {
        if (scope == RateLimit.Scope.USER_OR_IP) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof AuthPrincipal p) {
                return "u:" + p.userId();
            }
        }
        String ip = clientIpResolver != null ? clientIpResolver.resolve(request) : request.getRemoteAddr();
        return "ip:" + ip;
    }

    private record BucketEntry(int limit, Bucket bucket) {}
}
