package com.fuzstar.backend.configcenter;

import com.fuzstar.backend.community.mapper.AnnouncementMapper;
import com.fuzstar.backend.community.model.Announcement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BootstrapCapabilitiesServiceTest {

    @Mock
    private DynamicConfigService configService;
    @Mock
    private AnnouncementMapper announcementMapper;
    @InjectMocks
    private BootstrapCapabilitiesService service;

    @Test
    void bootstrap_exposesMaintenanceFlagsPublicConfigsPinnedAnnouncementsAndCaches() {
        Map<String, String> pub = Map.of(
                "site.maintenance.enabled", "true",
                "site.maintenance.message", "Upgrading DB",
                "feature.dm.enabled", "false"
        );
        Announcement pinned = new Announcement();
        pinned.setId(7L);
        pinned.setTitle("Welcome");
        when(configService.getPublicConfigs()).thenReturn(pub);
        when(announcementMapper.selectList(any())).thenReturn(List.of(pinned));

        Map<String, Object> first = service.bootstrap();
        Map<String, Object> second = service.bootstrap();

        assertThat(first)
                .containsEntry("maintenanceEnabled", true)
                .containsEntry("maintenanceMessage", "Upgrading DB")
                .containsEntry("configs", pub);
        @SuppressWarnings("unchecked")
        List<Announcement> announcements = (List<Announcement>) first.get("pinnedAnnouncements");
        assertThat(announcements).extracting(Announcement::getTitle).containsExactly("Welcome");
        assertThat(second).isSameAs(first);
        verify(configService, times(1)).getPublicConfigs();
    }
}
