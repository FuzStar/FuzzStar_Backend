package com.fuzstar.backend.media.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.model.MediaAsset;
import com.fuzstar.backend.ops.metrics.FuzzStarMetrics;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Scheduled garbage collection for abandoned/pending media assets older than configured grace window.
 */
@Service
public class OrphanMediaCleanupJob {
    private static final Logger log = LoggerFactory.getLogger(OrphanMediaCleanupJob.class);

    private final MediaAssetMapper mediaMapper;
    private final DynamicConfigService configService;

    @Autowired(required = false)
    private FuzzStarMetrics metrics;

    public OrphanMediaCleanupJob(MediaAssetMapper mediaMapper, DynamicConfigService configService) {
        this.mediaMapper = mediaMapper;
        this.configService = configService;
    }

    @Scheduled(cron = "0 15 4 * * *")
    @SchedulerLock(name = "orphanMediaGcJob", lockAtMostFor = "PT10M")
    public void cleanupOrphanMedia() {
        if (!configService.getBoolean("media.orphan_gc.enabled")) {
            return;
        }
        int graceHours = Math.max(1, configService.getInt("media.orphan_gc.grace_hours"));
        OffsetDateTime cutoff = OffsetDateTime.now().minusHours(graceHours);

        List<MediaAsset> orphans = mediaMapper.selectList(new LambdaQueryWrapper<MediaAsset>()
                .eq(MediaAsset::getModerationStatus, "ORPHAN")
                .isNull(MediaAsset::getDeletedAt)
                .lt(MediaAsset::getCreatedAt, cutoff)
                .last("LIMIT 200"));
        long cleaned = 0;
        OffsetDateTime now = OffsetDateTime.now();
        for (MediaAsset m : orphans) {
            m.setDeletedAt(now);
            mediaMapper.updateById(m);
            cleaned++;
        }
        if (cleaned > 0) {
            log.info("OrphanMediaCleanupJob soft-deleted {} orphan media records older than {}h", cleaned, graceHours);
            if (metrics != null) {
                metrics.incrementOrphanMediaCleaned(cleaned);
            }
        }
    }
}
