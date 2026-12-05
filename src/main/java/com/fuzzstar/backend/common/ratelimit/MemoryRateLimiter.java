package com.fuzzstar.backend.common.ratelimit;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 单机内存限流器，固定窗口计数。
 * 多实例部署时需要替换为基于 Redis 的实现，方法语义保持不变。
 */
@Component
public class MemoryRateLimiter {

    private static final int CLEAN_THRESHOLD = 10_000;
    private static final long ENTRY_MAX_AGE = Duration.ofDays(2).toMillis();

    private final Map<String, Window> store = new ConcurrentHashMap<>();

    record Window(long start, int count) {
    }

    /**
     * 窗口内计数未达上限则计数并放行，否则拒绝。
     */
    public boolean tryAcquire(String key, Duration window, int limit) {
        long now = System.currentTimeMillis();
        for (int i = 0; i < 3; i++) {
            Window current = store.get(key);
            if (current == null || now - current.start() >= window.toMillis()) {
                Window previous = store.putIfAbsent(key, new Window(now, 1));
                if (previous == null) {
                    cleanup();
                    return true;
                }
                current = previous;
            }
            if (current.count() >= limit) {
                return false;
            }
            if (store.replace(key, current, new Window(current.start(), current.count() + 1))) {
                cleanup();
                return true;
            }
        }
        return false;
    }

    public void reset(String key) {
        store.remove(key);
    }

    private void cleanup() {
        if (store.size() <= CLEAN_THRESHOLD) {
            return;
        }
        long now = System.currentTimeMillis();
        store.entrySet().removeIf(e -> now - e.getValue().start() > ENTRY_MAX_AGE);
    }
}
