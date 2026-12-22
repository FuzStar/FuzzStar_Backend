package com.fuzstar.backend.common.cache;

import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.penalty.model.UserPenalty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

/**
 * Short-lived per-user auth/penalty cache to cut per-request DB round trips.
 * Explicitly invalidated by every mutation path so ban/revocation remains immediate.
 */
@Component
public class AuthStateCache {
    private final Cache<Long, User> users = Caffeine.newBuilder()
            .maximumSize(20_000).expireAfterWrite(Duration.ofSeconds(5)).build();
    private final Cache<Long, List<UserPenalty>> penalties = Caffeine.newBuilder()
            .maximumSize(20_000).expireAfterWrite(Duration.ofSeconds(10)).build();

    public User getUser(Long userId, Supplier<User> loader) {
        User cached = users.getIfPresent(userId);
        if (cached != null) return cached;
        User loaded = loader.get();
        if (loaded != null) users.put(userId, loaded);
        return loaded;
    }

    public List<UserPenalty> getPenalties(Long userId, Supplier<List<UserPenalty>> loader) {
        List<UserPenalty> cached = penalties.getIfPresent(userId);
        if (cached != null) return cached;
        List<UserPenalty> loaded = loader.get();
        List<UserPenalty> safe = loaded == null ? List.of() : List.copyOf(loaded);
        penalties.put(userId, safe);
        return safe;
    }

    public void evictUser(Long userId) {
        if (userId != null) {
            users.invalidate(userId);
            penalties.invalidate(userId);
        }
    }

    public void evictPenalties(Long userId) {
        if (userId != null) penalties.invalidate(userId);
    }

    public void evictAllPenalties() {
        penalties.invalidateAll();
    }
}
