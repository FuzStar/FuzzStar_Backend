package com.fuzstar.backend.platform.service;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Periodically aggregates trending public tags directly in PostgreSQL using unnest(tags).
 */
@Service
public class TrendingTagAggregationJob {
    private static final Logger log = LoggerFactory.getLogger(TrendingTagAggregationJob.class);

    private final JdbcTemplate jdbcTemplate;

    public TrendingTagAggregationJob(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Scheduled(fixedDelay = 600_000L, initialDelay = 60_000L)
    @SchedulerLock(name = "trendingTagAggregationJob", lockAtMostFor = "PT5M")
    @Transactional
    public void refreshSnapshots() {
        try {
            jdbcTemplate.update("DELETE FROM trending_tag_snapshots");
            jdbcTemplate.update("""
                    INSERT INTO trending_tag_snapshots (tag, artwork_count, computed_at)
                    SELECT lower(trim(t)) AS tag, COUNT(*) AS cnt, NOW()
                    FROM artworks, unnest(tags) AS t
                    WHERE visibility = 'PUBLIC'
                      AND moderation_status = 'APPROVED'
                      AND publish_status = 'PUBLISHED'
                      AND deleted_at IS NULL
                      AND trim(t) <> ''
                    GROUP BY lower(trim(t))
                    ORDER BY cnt DESC
                    LIMIT 100
                    """);
        } catch (Exception e) {
            log.warn("Trending tag snapshot refresh skipped: {}", e.getMessage());
        }
    }
}
