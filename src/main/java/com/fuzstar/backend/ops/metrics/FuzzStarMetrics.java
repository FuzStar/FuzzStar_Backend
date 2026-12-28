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
    private final Counter outboxSent;
    private final Counter outboxDead;
    private final Counter counterFlushes;
    private final Counter dpopRejected;
    private final Counter authLoginSuccess;
    private final Counter authLoginFailure;
    private final Counter forumTopicsCreated;
    private final Counter forumPostsCreated;
    private final Counter forumSlowModeRejected;
    private final Counter forumAnonymousRevealed;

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
        this.outboxSent = Counter.builder("fuzzstar_outbox_sent_total")
                .description("Total transactional outbox events successfully dispatched")
                .register(registry);
        this.outboxDead = Counter.builder("fuzzstar_outbox_dead_total")
                .description("Total transactional outbox events moved to dead-letter queue")
                .register(registry);
        this.counterFlushes = Counter.builder("fuzzstar_counter_flushes_total")
                .description("Total Redis write-behind counter flushes to PostgreSQL")
                .register(registry);
        this.dpopRejected = Counter.builder("fuzzstar_dpop_rejected_total")
                .description("Total rejected DPoP proof validations")
                .register(registry);
        this.authLoginSuccess = Counter.builder("fuzzstar_auth_login_total")
                .tag("outcome", "success")
                .description("Total successful login attempts")
                .register(registry);
        this.authLoginFailure = Counter.builder("fuzzstar_auth_login_total")
                .tag("outcome", "failure")
                .description("Total failed login attempts")
                .register(registry);
        this.forumTopicsCreated = Counter.builder("fuzzstar_forum_topics_created_total")
                .description("Total forum topics created")
                .register(registry);
        this.forumPostsCreated = Counter.builder("fuzzstar_forum_posts_created_total")
                .description("Total forum reply posts created")
                .register(registry);
        this.forumSlowModeRejected = Counter.builder("fuzzstar_forum_slow_mode_rejected_total")
                .description("Total forum replies rejected by slow-mode limiter")
                .register(registry);
        this.forumAnonymousRevealed = Counter.builder("fuzzstar_forum_anonymous_revealed_total")
                .description("Total admin/moderator reveals of anonymous forum authors")
                .register(registry);
    }

    public void incrementOpenApiRequests() { openApiRequests.increment(); }
    public void incrementDevAppsCreated() { devAppsCreated.increment(); }
    public void incrementOrphanMediaCleaned(long count) { if (count > 0) orphanMediaCleaned.increment(count); }
    public void incrementOutboxSent() { outboxSent.increment(); }
    public void incrementOutboxDead() { outboxDead.increment(); }
    public void incrementCounterFlushes(long count) { if (count > 0) counterFlushes.increment(count); }
    public void incrementDpopRejected() { dpopRejected.increment(); }
    public void incrementAuthLoginSuccess() { authLoginSuccess.increment(); }
    public void incrementAuthLoginFailure() { authLoginFailure.increment(); }
    public void incrementForumTopicsCreated() { forumTopicsCreated.increment(); }
    public void incrementForumPostsCreated() { forumPostsCreated.increment(); }
    public void incrementForumSlowModeRejected() { forumSlowModeRejected.increment(); }
    public void incrementForumAnonymousRevealed() { forumAnonymousRevealed.increment(); }
}
