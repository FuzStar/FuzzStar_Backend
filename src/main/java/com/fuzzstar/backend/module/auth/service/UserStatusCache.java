package com.fuzzstar.backend.module.auth.service;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 用户账号状态短缓存：供认证后过滤器逐请求判封禁用，
 * 避免 Each 请求都打库。正常状态缓存 60s；封禁操作立即驱逐缓存，
 * 使封禁在已签发访问令牌（TTL 2h）上即时生效。
 */
@Component
public class UserStatusCache {

    private record Entry(int status, Instant expiresAt) {
    }

    private static final long TTL_SECONDS = 60;
    private static final int STATUS_BANNED = 1;

    private final Map<Long, Entry> cache = new ConcurrentHashMap<>();
    private final UserService userService;

    public UserStatusCache(UserService userService) {
        this.userService = userService;
    }

    /** true 表示该用户当前处于封禁状态（带短缓存） */
    public boolean isBanned(long userId) {
        Entry entry = cache.get(userId);
        Instant now = Instant.now();
        if (entry != null && now.isBefore(entry.expiresAt())) {
            return entry.status() == STATUS_BANNED;
        }
        var user = userService.getById(userId);
        int status = user == null ? -1 : user.getStatus() == null ? 0 : user.getStatus();
        cache.put(userId, new Entry(status, now.plusSeconds(TTL_SECONDS)));
        return status == STATUS_BANNED;
    }

    /** 封禁/解封后调用，令新状态立即生效 */
    public void evict(long userId) {
        cache.remove(userId);
    }
}
