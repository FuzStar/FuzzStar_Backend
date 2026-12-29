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
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnectionFactory;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
public class ShedLockConfig {
    private static final Logger log = LoggerFactory.getLogger(ShedLockConfig.class);
    private static final long WARN_INTERVAL_NANOS = Duration.ofSeconds(30).toNanos();

    @Bean
    public LockProvider lockProvider(RedisConnectionFactory connectionFactory) {
        LockProvider delegate = new RedisLockProvider(connectionFactory, "fuzzstar");
        return new FailSoftLockProvider(delegate);
    }

    /** Wraps a delegate LockProvider; lock-backend outages skip the tick and log a throttled warning. */
    static final class FailSoftLockProvider implements LockProvider {
        private final LockProvider delegate;
        private final AtomicLong lastWarnNanos = new AtomicLong(0L);

        FailSoftLockProvider(LockProvider delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<SimpleLock> lock(LockConfiguration lockConfiguration) {
            try {
                return delegate.lock(lockConfiguration)
                        .map(inner -> () -> {
                            try {
                                inner.unlock();
                            } catch (DataAccessException ex) {
                                warnThrottled("Scheduler lock unlock failed for '{}': {}",
                                        lockConfiguration.getName(), ex.getMessage());
                            }
                        });
            } catch (DataAccessException ex) {
                warnThrottled("Scheduler lock backend unavailable, skipping '{}' this tick: {}",
                        lockConfiguration.getName(), ex.getMessage());
                return Optional.empty();
            }
        }

        private void warnThrottled(String template, String lockName, String message) {
            long now = System.nanoTime();
            long last = lastWarnNanos.get();
            if ((last == 0L || now - last >= WARN_INTERVAL_NANOS) && lastWarnNanos.compareAndSet(last, now)) {
                log.warn(template, lockName, message);
            }
        }
    }
}
