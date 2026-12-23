package com.fuzstar.backend.ops.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Custom Micrometer business metrics exposed via Actuator / Prometheus.
 */
@Component
public class FuzzStarMetrics {
    private final Counter openApiRequests;
    private final Counter devAppsCreated;
    private final Counter orphanMediaCleaned;

    public FuzzStarMetrics(MeterRegistry registry) {
        this.openApiRequests = Counter.builder("fuzzstar_open_api_requests_total")
                .description("Total Open API requests authenticated with developer API keys")
                .register(registry);
        this.devAppsCreated = Counter.builder("fuzzstar_dev_apps_created_total")
                .description("Total developer OAuth2 apps created")
                .register(registry);
        this.orphanMediaCleaned = Counter.builder("fuzzstar_orphan_media_cleaned_total")
                .description("Total orphan media records cleaned by scheduled GC")
                .register(registry);
    }

    public void incrementOpenApiRequests() { openApiRequests.increment(); }
    public void incrementDevAppsCreated() { devAppsCreated.increment(); }
    public void incrementOrphanMediaCleaned(long count) { if (count > 0) orphanMediaCleaned.increment(count); }
}
