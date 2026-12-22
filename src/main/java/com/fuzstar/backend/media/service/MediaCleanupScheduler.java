package com.fuzstar.backend.media.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.model.MediaAsset;
import com.fuzstar.backend.media.storage.S3StorageService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Periodically removes RustFS/S3 objects belonging to soft-deleted media assets after retention period.
 */
@Component
public class MediaCleanupScheduler {
    private static final Logger log = LoggerFactory.getLogger(MediaCleanupScheduler.class);

    private final MediaAssetMapper mediaMapper;
    private final S3StorageService storage;
    private final DynamicConfigService configService;

    public MediaCleanupScheduler(MediaAssetMapper mediaMapper,
                                 S3StorageService storage,
                                 DynamicConfigService configService) {
        this.mediaMapper = mediaMapper;
        this.storage = storage;
        this.configService = configService;
    }

    @Scheduled(cron = "0 30 3 * * *")
    @SchedulerLock(name = "mediaOrphanCleanupJob", lockAtMostFor = "PT10M")
    public void cleanupDeletedMedia() {
        int retentionDays = configService.getInt("media.cleanup.orphan_retention_days");
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(retentionDays);
        List<MediaAsset> expired = mediaMapper.selectList(new LambdaQueryWrapper<MediaAsset>()
                .isNotNull(MediaAsset::getDeletedAt)
                .le(MediaAsset::getDeletedAt, cutoff)
                .last("LIMIT 100"));
        for (MediaAsset asset : expired) {
            try {
                storage.deleteObject(asset.getOriginalKey());
                storage.deleteObject(asset.getDisplayKey());
                storage.deleteObject(asset.getThumbKey());
                mediaMapper.deleteById(asset.getId());
            } catch (Exception e) {
                log.warn("Failed to cleanup mediaId={}: {}", asset.getId(), e.getMessage());
            }
        }
    }
}
