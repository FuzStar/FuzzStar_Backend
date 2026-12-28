package com.fuzstar.backend.configcenter;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.community.mapper.AnnouncementMapper;
import com.fuzstar.backend.community.model.Announcement;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class BootstrapCapabilitiesService {

    private final DynamicConfigService configService;
    private final AnnouncementMapper announcementMapper;
    private final Cache<String, Map<String, Object>> cache = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(15))
            .maximumSize(2)
            .build();

    public BootstrapCapabilitiesService(DynamicConfigService configService,
                                        AnnouncementMapper announcementMapper) {
        this.configService = configService;
        this.announcementMapper = announcementMapper;
    }

    public Map<String, Object> bootstrap() {
        return cache.get("bootstrap", k -> {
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
    }
}
