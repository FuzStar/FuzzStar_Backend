package com.fuzstar.backend.common.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.function.Supplier;

/**
 * Local read-through cache for public, non-personalized GET endpoints.
 * Entries expire in 30s; write paths evict by prefix for immediate consistency.
 */
@Component
public class PublicContentCache {
    private final Cache<String, Object> cache = Caffeine.newBuilder()
            .maximumSize(2_000).expireAfterWrite(Duration.ofSeconds(30)).build();

    @SuppressWarnings("unchecked")
    public <T> T get(String key, Supplier<T> loader) {
        return (T) cache.get(key, k -> loader.get());
    }

    public void evict(String key) {
        cache.invalidate(key);
    }

    public void evictByPrefix(String prefix) {
        for (String key : new ArrayList<>(cache.asMap().keySet())) {
            if (key.startsWith(prefix)) cache.invalidate(key);
        }
    }
}
