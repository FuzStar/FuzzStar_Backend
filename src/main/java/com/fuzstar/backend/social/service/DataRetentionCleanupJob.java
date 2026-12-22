package com.fuzstar.backend.social.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.social.mapper.NotificationMapper;
import com.fuzstar.backend.social.model.Notification;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;

/**
 * Scheduled cold-data retention cleanup (void return required by ShedLock).
 */
@Service
public class DataRetentionCleanupJob {

    private final NotificationMapper notificationMapper;
    private final DynamicConfigService configService;

    public DataRetentionCleanupJob(NotificationMapper notificationMapper, DynamicConfigService configService) {
        this.notificationMapper = notificationMapper;
        this.configService = configService;
    }

    @Scheduled(cron = "0 0 4 * * *")
    @SchedulerLock(name = "dataRetentionCleanupJob", lockAtMostFor = "PT10M")
    public void cleanupOldReadNotifications() {
        int days = 90;
        try {
            int configured = configService.getInt("retention.read_notifications_days");
            if (configured > 0) days = configured;
        } catch (Exception ignored) {
            days = 90;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(days);
        notificationMapper.delete(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getIsRead, true)
                .lt(Notification::getCreatedAt, cutoff));
    }
}
