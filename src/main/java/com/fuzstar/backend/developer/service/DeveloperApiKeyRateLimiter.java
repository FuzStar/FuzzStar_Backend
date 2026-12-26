package com.fuzstar.backend.developer.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Per-API-key distributed rate limiter backed by Bucket4j + Redis (with in-memory fallback).
 */
@Component
public class DeveloperApiKeyRateLimiter {
    private final ProxyManager<String> proxyManager;
    private final Cache<String, BucketEntry> localBuckets = Caffeine.newBuilder()
            .maximumSize(50_000)
            .expireAfterAccess(Duration.ofMinutes(10))
            .build();

    public DeveloperApiKeyRateLimiter() {
        this((ProxyManager<String>) null);
    }

    @Autowired
    public DeveloperApiKeyRateLimiter(ObjectProvider<ProxyManager<String>> proxyManagerProvider) {
        this(proxyManagerProvider == null ? null : proxyManagerProvider.getIfAvailable());
    }

    public DeveloperApiKeyRateLimiter(ProxyManager<String> proxyManager) {
        this.proxyManager = proxyManager;
    }

    public RateLimitResult consume(Long keyId, int limitPerMinute) {
        int limit = Math.max(1, limitPerMinute);
        String bucketKey = "fs:openapi:rl:" + keyId;
        Bucket bucket = resolveBucket(bucketKey, limit);
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "API key rate limit exceeded");
        }
        return new RateLimitResult(limit, probe.getRemainingTokens());
    }

    private Bucket resolveBucket(String key, int limit) {
        if (proxyManager != null) {
            BucketConfiguration cfg = BucketConfiguration.builder()
                    .addLimit(Bandwidth.builder()
                            .capacity(limit)
                            .refillGreedy(limit, Duration.ofMinutes(1))
                            .build())
                    .build();
            return proxyManager.builder().build(key, () -> cfg);
        }
        BucketEntry entry = localBuckets.asMap().compute(key, (k, existing) -> {
            if (existing == null || existing.limit != limit) {
                Bucket b = Bucket.builder()
                        .addLimit(Bandwidth.builder()
                                .capacity(limit)
                                .refillGreedy(limit, Duration.ofMinutes(1))
                                .build())
                        .build();
                return new BucketEntry(limit, b);
            }
            return existing;
        });
        return entry.bucket;
    }

    public record RateLimitResult(int limit, long remaining) {}
    private record BucketEntry(int limit, Bucket bucket) {}
}
