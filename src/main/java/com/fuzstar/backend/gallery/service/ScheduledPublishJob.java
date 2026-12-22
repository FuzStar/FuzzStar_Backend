package com.fuzstar.backend.gallery.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

/**
 * Automatically publishes artworks whose scheduled_publish_at timestamp has arrived.
 */
@Service
public class ScheduledPublishJob {

    private final ArtworkMapper artworkMapper;

    public ScheduledPublishJob(ArtworkMapper artworkMapper) {
        this.artworkMapper = artworkMapper;
    }

    @Scheduled(fixedDelay = 60_000L)
    @SchedulerLock(name = "scheduledArtworkPublishJob", lockAtMostFor = "PT2M")
    public int publishDueArtworks() {
        OffsetDateTime now = OffsetDateTime.now();
        return artworkMapper.update(null, new LambdaUpdateWrapper<Artwork>()
                .eq(Artwork::getPublishStatus, "SCHEDULED")
                .le(Artwork::getScheduledPublishAt, now)
                .isNull(Artwork::getDeletedAt)
                .set(Artwork::getPublishStatus, "PUBLISHED")
                .set(Artwork::getPublishedAt, now)
                .set(Artwork::getUpdatedAt, now));
    }
}
