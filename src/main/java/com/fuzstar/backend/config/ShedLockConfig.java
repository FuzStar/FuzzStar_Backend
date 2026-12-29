package com.fuzstar.backend.config;

import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import net.javacrumbs.shedlock.provider.redis.spring.RedisLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
public class ShedLockConfig {
    private static final Logger log = LoggerFactory.getLogger(ShedLockConfig.class);
    private static final long WARN_INTERVAL_MS = 30_000L;

    @Bean
    public LockProvider lockProvider(RedisConnectionFactory connectionFactory) {
        LockProvider delegate = new RedisLockProvider(connectionFactory, "fuzzstar");
        // 2026-12-29: fail-soft guard. When Redis is unreachable, RedisLockProvider.lock() throws on every
        // scheduled tick (every 10-15s), and Spring logs a full stack trace each time forever. Return an empty
        // lock instead so the tick is skipped quietly (throttled single-line warning), never an error storm.
        return new FailSoftLockProvider(delegate);
    }

    /** Wraps a delegate LockProvider; Redis outages skip the tick instead of throwing from every scheduled job. */
    static final class FailSoftLockProvider implements LockProvider {
        private final LockProvider delegate;
        private final AtomicLong lastWarnAt = new AtomicLong(0L);

        FailSoftLockProvider(LockProvider delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<SimpleLock> lock(LockConfiguration lockConfiguration) {
            try {
                return delegate.lock(lockConfiguration);
            } catch (RuntimeException ex) {
                long now = System.currentTimeMillis();
                long last = lastWarnAt.get();
                if (now - last >= WARN_INTERVAL_MS && lastWarnAt.compareAndSet(last, now)) {
                    log.warn("Scheduler lock backend unavailable, skipping '{}' this tick: {}",
                            lockConfiguration.getName(), ex.getMessage());
                }
                return Optional.empty();
            }
        }
    }
}