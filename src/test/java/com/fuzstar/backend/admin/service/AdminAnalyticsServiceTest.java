package com.fuzstar.backend.admin.service;

import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.penalty.mapper.UserPenaltyMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminAnalyticsServiceTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private ArtworkMapper artworkMapper;
    @Mock
    private MediaAssetMapper mediaAssetMapper;
    @Mock
    private ModerationTaskMapper taskMapper;
    @Mock
    private ReportMapper reportMapper;
    @Mock
    private UserPenaltyMapper penaltyMapper;
    @InjectMocks
    private AdminAnalyticsService service;

    @Test
    void overview_aggregatesCountsAndCachesResultWithinTtl() {
        when(userMapper.selectCount(any())).thenReturn(100L, 5L);
        when(artworkMapper.selectCount(any())).thenReturn(200L, 12L);
        when(taskMapper.selectCount(any())).thenReturn(3L);
        when(reportMapper.selectCount(any())).thenReturn(1L);
        when(penaltyMapper.selectCount(any())).thenReturn(2L);
        when(mediaAssetMapper.selectCount(any())).thenReturn(300L);

        Map<String, Object> first = service.overview();
        Map<String, Object> second = service.overview();

        assertThat(first)
                .containsEntry("totalActiveUsers", 100L)
                .containsEntry("newUsersLast24h", 5L)
                .containsEntry("totalPublishedArtworks", 200L)
                .containsEntry("newArtworksLast24h", 12L)
                .containsEntry("pendingModerationTasks", 3L)
                .containsEntry("openReports", 1L)
                .containsEntry("activePenalties", 2L)
                .containsEntry("totalActiveMediaCount", 300L);
        assertThat((String) first.get("generatedAt")).isNotBlank();
        assertThat(second).isSameAs(first);
        verify(userMapper, times(2)).selectCount(any());
    }
}
