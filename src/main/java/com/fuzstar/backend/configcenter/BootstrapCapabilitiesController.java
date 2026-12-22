package com.fuzstar.backend.configcenter;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.community.mapper.AnnouncementMapper;
import com.fuzstar.backend.community.model.Announcement;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Public Bootstrap Capabilities")
public class BootstrapCapabilitiesController {

    private final DynamicConfigService configService;
    private final AnnouncementMapper announcementMapper;
    private final Cache<String, Map<String, Object>> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(15))
            .maximumSize(2)
            .build();

    public BootstrapCapabilitiesController(DynamicConfigService configService,
                                           AnnouncementMapper announcementMapper) {
        this.configService = configService;
        this.announcementMapper = announcementMapper;
    }

    @GetMapping("/api/v1/bootstrap")
    @Operation(summary = "Aggregated first-load bootstrap payload for React SPA (15s cache)")
    public ApiResponse<Map<String, Object>> bootstrap() {
        Map<String, Object> data = cache.get("bootstrap", k -> {
            Map<String, String> pub = configService.getPublicConfigs();
            List<Announcement> pinned = announcementMapper.selectList(new LambdaQueryWrapper<Announcement>()
                    .eq(Announcement::getPublished, true)
                    .eq(Announcement::getPinned, true)
                    .orderByDesc(Announcement::getCreatedAt)
                    .last("LIMIT 5"));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("maintenanceEnabled", Boolean.parseBoolean(pub.getOrDefault("site.maintenance.enabled", "false")));
            m.put("maintenanceMessage", pub.getOrDefault("site.maintenance.message", ""));
            m.put("configs", pub);
            m.put("pinnedAnnouncements", pinned);
            return m;
        });
        return ApiResponse.ok(data);
    }
}
