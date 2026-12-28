package com.fuzstar.backend.admin.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.model.MediaAsset;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.model.Report;
import com.fuzstar.backend.penalty.mapper.UserPenaltyMapper;
import com.fuzstar.backend.penalty.model.UserPenalty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AdminAnalyticsService {

    private final UserMapper userMapper;
    private final ArtworkMapper artworkMapper;
    private final MediaAssetMapper mediaAssetMapper;
    private final ModerationTaskMapper taskMapper;
    private final ReportMapper reportMapper;
    private final UserPenaltyMapper penaltyMapper;
    private final Cache<String, Map<String, Object>> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(30))
            .maximumSize(4)
            .build();

    public AdminAnalyticsService(UserMapper userMapper,
                                 ArtworkMapper artworkMapper,
                                 MediaAssetMapper mediaAssetMapper,
                                 ModerationTaskMapper taskMapper,
                                 ReportMapper reportMapper,
                                 UserPenaltyMapper penaltyMapper) {
        this.userMapper = userMapper;
        this.artworkMapper = artworkMapper;
        this.mediaAssetMapper = mediaAssetMapper;
        this.taskMapper = taskMapper;
        this.reportMapper = reportMapper;
        this.penaltyMapper = penaltyMapper;
    }

    public Map<String, Object> overview() {
        return cache.get("overview", k -> computeOverview());
    }

    private Map<String, Object> computeOverview() {
        OffsetDateTime since24h = OffsetDateTime.now().minusHours(24);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totalActiveUsers", userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getStatus, "ACTIVE").isNull(User::getDeletedAt)));
        m.put("newUsersLast24h", userMapper.selectCount(new LambdaQueryWrapper<User>()
                .ge(User::getCreatedAt, since24h)));
        m.put("totalPublishedArtworks", artworkMapper.selectCount(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getPublishStatus, "PUBLISHED").isNull(Artwork::getDeletedAt)));
        m.put("newArtworksLast24h", artworkMapper.selectCount(new LambdaQueryWrapper<Artwork>()
                .ge(Artwork::getCreatedAt, since24h).isNull(Artwork::getDeletedAt)));
        m.put("pendingModerationTasks", taskMapper.selectCount(new LambdaQueryWrapper<ModerationTask>()
                .eq(ModerationTask::getStatus, "PENDING")));
        m.put("openReports", reportMapper.selectCount(new LambdaQueryWrapper<Report>()
                .eq(Report::getStatus, "OPEN")));
        m.put("activePenalties", penaltyMapper.selectCount(new LambdaQueryWrapper<UserPenalty>()
                .eq(UserPenalty::getStatus, "ACTIVE")));
        m.put("totalActiveMediaCount", mediaAssetMapper.selectCount(new LambdaQueryWrapper<MediaAsset>()
                .isNull(MediaAsset::getDeletedAt)));
        m.put("generatedAt", OffsetDateTime.now().toString());
        return m;
    }
}
