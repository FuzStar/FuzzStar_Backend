package com.fuzstar.backend.admin.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/analytics")
@PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
@Tag(name = "Admin Governance Analytics")
public class AdminAnalyticsController {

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

    public AdminAnalyticsController(UserMapper userMapper,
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

    @GetMapping("/overview")
    @Operation(summary = "Cached governance overview metrics (30s TTL)")
    public ApiResponse<Map<String, Object>> overview() {
        Map<String, Object> data = cache.get("overview", k -> computeOverview());
        return ApiResponse.ok(data);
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
