package com.fuzstar.backend.common.cache;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.ops.metrics.FuzzStarMetrics;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Redis Write-Behind counter buffer for hot artwork likes to eliminate PostgreSQL row-lock contention.
 */
@Service
public class CounterBufferService {
    public static final String LIKE_BUFFER_KEY = "fs:cnt:art:like";
    private static final Logger log = LoggerFactory.getLogger(CounterBufferService.class);

    private final DynamicConfigService configService;
    @Autowired(required = false)
    private StringRedisTemplate redis;
    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;
    @Autowired(required = false)
    private FuzzStarMetrics metrics;

    public CounterBufferService(DynamicConfigService configService) {
        this.configService = configService;
    }

    public boolean bufferArtworkLikeDelta(Long artworkId, long delta) {
        if (redis == null || artworkId == null || delta == 0 || !isEnabled()) {
            return false;
        }
        redis.opsForHash().increment(LIKE_BUFFER_KEY, String.valueOf(artworkId), delta);
        return true;
    }

    public long getPendingLikeDelta(Long artworkId) {
        if (redis == null || artworkId == null || !isEnabled()) {
            return 0L;
        }
        Object raw = redis.opsForHash().get(LIKE_BUFFER_KEY, String.valueOf(artworkId));
        if (raw == null) return 0L;
        try {
            return Long.parseLong(String.valueOf(raw));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    @Scheduled(fixedDelay = 10_000L, initialDelay = 20_000L)
    @SchedulerLock(name = "flushCounterBufferJob", lockAtMostFor = "PT1M")
    public void flushArtworkLikes() {
        if (redis == null || jdbcTemplate == null || !isEnabled()) {
            return;
        }
        Map<Object, Object> entries = redis.opsForHash().entries(LIKE_BUFFER_KEY);
        if (entries == null || entries.isEmpty()) {
            return;
        }
        int flushed = 0;
        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            String field = String.valueOf(entry.getKey());
            long delta;
            try {
                delta = Long.parseLong(String.valueOf(entry.getValue()));
            } catch (NumberFormatException e) {
                continue;
            }
            if (delta == 0) {
                redis.opsForHash().delete(LIKE_BUFFER_KEY, field);
                continue;
            }
            try {
                Long artworkId = Long.parseLong(field);
                jdbcTemplate.update("UPDATE artworks SET like_count = GREATEST(0, like_count + ?) WHERE id = ?", delta, artworkId);
                Long remaining = redis.opsForHash().increment(LIKE_BUFFER_KEY, field, -delta);
                if (remaining != null && remaining == 0L) {
                    redis.opsForHash().delete(LIKE_BUFFER_KEY, field);
                }
                flushed++;
            } catch (Exception e) {
                log.warn("Counter buffer flush failed for artworkId={}: {}", field, e.getMessage());
            }
        }
        if (flushed > 0 && metrics != null) {
            metrics.incrementCounterFlushes(flushed);
        }
    }

    private boolean isEnabled() {
        try {
            return configService.getBoolean("performance.counter_buffer.enabled");
        } catch (Exception e) {
            return false;
        }
    }
}
