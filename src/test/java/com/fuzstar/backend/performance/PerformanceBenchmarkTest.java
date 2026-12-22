package com.fuzstar.backend.performance;

import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.common.web.ResponseIntegrityFilter;
import com.fuzstar.backend.config.SecurityProperties;
import com.fuzstar.backend.security.auth.EmailTemplateService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lightweight performance regression gate (runs on every CI batch).
 * Thresholds are intentionally generous for shared CI runners while still
 * catching algorithmic regressions (e.g. accidental O(n^2) or blocking calls).
 */
class PerformanceBenchmarkTest {

    @Test
    void hotPathsShouldStayFastWithinRegressionBudget() {
        byte[] body = "{\"items\":[]}".getBytes(StandardCharsets.UTF_8);

        // Warm up JIT
        for (int i = 0; i < 200; i++) {
            ResponseIntegrityFilter.sign("k", "GET\n/api/v1/fursonas\ntrace\n", body);
            AuditLogService.computeEntryHash("GENESIS", 1L, "LOGIN", "USER", "1", "{}", "ip", "trace");
        }

        long t0 = System.nanoTime();
        for (int i = 0; i < 5_000; i++) {
            ResponseIntegrityFilter.sign("k", "GET\n/api/v1/fursonas\ntrace" + i + "\n", body);
        }
        long signMs = (System.nanoTime() - t0) / 1_000_000;

        long t1 = System.nanoTime();
        for (int i = 0; i < 5_000; i++) {
            AuditLogService.computeEntryHash("prev", (long) i, "EVENT", "USER", "1", "{\"k\":\"v\"}", "ip", "trace" + i);
        }
        long auditHashMs = (System.nanoTime() - t1) / 1_000_000;

        Cache<String, String> cache = Caffeine.newBuilder().maximumSize(1_000).expireAfterWrite(Duration.ofSeconds(5)).build();
        long t2 = System.nanoTime();
        for (int i = 0; i < 10_000; i++) {
            cache.put("k" + (i % 100), "v" + i);
            assertThat(cache.getIfPresent("k" + (i % 100))).isNotNull();
        }
        long cacheMs = (System.nanoTime() - t2) / 1_000_000;

        SecurityProperties props = new SecurityProperties();
        EmailTemplateService templates = new EmailTemplateService(props);
        long t3 = System.nanoTime();
        for (int i = 0; i < 1_000; i++) {
            templates.renderOtp("LOGIN", "123456", 300);
        }
        long emailMs = (System.nanoTime() - t3) / 1_000_000;

        System.out.printf("[PERF] sign_5000=%dms audit_hash_5000=%dms cache_10000=%dms email_render_1000=%dms%n",
                signMs, auditHashMs, cacheMs, emailMs);
        assertThat(signMs).isLessThan(2_000);
        assertThat(auditHashMs).isLessThan(2_000);
        assertThat(cacheMs).isLessThan(2_000);
        assertThat(emailMs).isLessThan(4_000);
    }
}
