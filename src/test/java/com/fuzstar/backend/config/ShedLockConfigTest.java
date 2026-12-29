package com.fuzstar.backend.config;

import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ShedLockConfigTest {

    private static LockConfiguration sampleConfig() {
        return new LockConfiguration(Instant.now(), "sampleJob", Duration.ofMinutes(1), Duration.ZERO);
    }

    @Test
    void shouldDelegateLockAndUnlockNormally() {
        AtomicBoolean unlocked = new AtomicBoolean(false);
        LockProvider delegate = cfg -> Optional.of(() -> unlocked.set(true));
        ShedLockConfig.FailSoftLockProvider provider = new ShedLockConfig.FailSoftLockProvider(delegate);

        Optional<SimpleLock> lock = provider.lock(sampleConfig());
        assertThat(lock).isPresent();
        lock.get().unlock();
        assertThat(unlocked).isTrue();
    }

    @Test
    void shouldFailSoftOnLockDataAccessExceptionAndUnlockDataAccessException() {
        LockProvider failingLock = cfg -> {
            throw new DataAccessResourceFailureException("redis down");
        };
        ShedLockConfig.FailSoftLockProvider provider = new ShedLockConfig.FailSoftLockProvider(failingLock);
        assertThat(provider.lock(sampleConfig())).isEmpty();

        LockProvider failingUnlock = cfg -> Optional.of(() -> {
            throw new DataAccessResourceFailureException("redis disconnected");
        });
        ShedLockConfig.FailSoftLockProvider unlockProvider = new ShedLockConfig.FailSoftLockProvider(failingUnlock);
        Optional<SimpleLock> lock = unlockProvider.lock(sampleConfig());
        assertThat(lock).isPresent();
        assertThatCode(() -> lock.get().unlock()).doesNotThrowAnyException();
    }

    @Test
    void shouldPropagateNonDataAccessProgrammingErrors() {
        LockProvider buggy = cfg -> {
            throw new IllegalArgumentException("bad config");
        };
        ShedLockConfig.FailSoftLockProvider provider = new ShedLockConfig.FailSoftLockProvider(buggy);
        assertThatThrownBy(() -> provider.lock(sampleConfig()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("bad config");
    }
}
