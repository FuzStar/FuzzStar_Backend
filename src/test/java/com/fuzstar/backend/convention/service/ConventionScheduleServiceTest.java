package com.fuzstar.backend.convention.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.time.AppTimeService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.convention.mapper.ConventionCheckinMapper;
import com.fuzstar.backend.convention.mapper.ConventionScheduleBookmarkMapper;
import com.fuzstar.backend.convention.mapper.ConventionScheduleMapper;
import com.fuzstar.backend.convention.model.ConventionSchedule;
import com.fuzstar.backend.convention.model.ConventionScheduleBookmark;
import com.fuzstar.backend.fursona.mapper.FursuitLogMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConventionScheduleServiceTest {

    @Mock
    private ConventionScheduleMapper scheduleMapper;
    @Mock
    private ConventionScheduleBookmarkMapper bookmarkMapper;
    @Mock
    private ConventionCheckinMapper checkinMapper;
    @Mock
    private FursuitLogMapper fursuitLogMapper;
    @Mock
    private ArtworkMapper artworkMapper;
    @Mock
    private DynamicConfigService configService;

    private ConventionScheduleService service;

    @BeforeEach
    void setUp() {
        // 2026-12-31T18:00:00Z is 2027-01-01 in Asia/Shanghai
        Clock fixed = Clock.fixed(Instant.parse("2026-12-31T18:00:00Z"), ZoneOffset.UTC);
        AppTimeService timeService = new AppTimeService(configService, fixed);
        service = new ConventionScheduleService(
                scheduleMapper, bookmarkMapper, checkinMapper, fursuitLogMapper, artworkMapper, timeService);
    }

    @Test
    void createSchedule_endAtBeforeOrEqualStartAt_throwsValidationFailed() {
        OffsetDateTime start = OffsetDateTime.of(2027, 5, 1, 10, 0, 0, 0, ZoneOffset.UTC);

        assertThatThrownBy(() -> service.createSchedule(1L, "Panel", "Main Hall", "desc", start, start, 9L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        verify(scheduleMapper, never()).insert(any(ConventionSchedule.class));
    }

    @Test
    void createSchedule_validInput_trimsFieldsAndPersists() {
        OffsetDateTime start = OffsetDateTime.of(2027, 5, 1, 10, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime end = start.plusHours(2);

        ConventionSchedule saved = service.createSchedule(
                10L, "  Fursuit Parade  ", null, "  Annual walk  ", start, end, 42L);

        ArgumentCaptor<ConventionSchedule> captor = ArgumentCaptor.forClass(ConventionSchedule.class);
        verify(scheduleMapper).insert(captor.capture());
        assertThat(captor.getValue().getConventionId()).isEqualTo(10L);
        assertThat(captor.getValue().getTitle()).isEqualTo("Fursuit Parade");
        assertThat(captor.getValue().getStageLocation()).isEmpty();
        assertThat(captor.getValue().getDescription()).isEqualTo("Annual walk");
        assertThat(captor.getValue().getCreatedBy()).isEqualTo(42L);
        assertThat(saved.getTitle()).isEqualTo("Fursuit Parade");
    }

    @Test
    void bookmark_missingSchedule_throwsNotFound() {
        when(scheduleMapper.selectById(99L)).thenReturn(null);

        assertThatThrownBy(() -> service.bookmark(99L, 7L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);

        verify(bookmarkMapper, never()).insert(any(ConventionScheduleBookmark.class));
    }

    @Test
    void bookmark_alreadyBookmarked_doesNotInsertDuplicate() {
        when(scheduleMapper.selectById(5L)).thenReturn(new ConventionSchedule());
        when(bookmarkMapper.selectOne(any())).thenReturn(new ConventionScheduleBookmark());

        service.bookmark(5L, 7L);

        verify(bookmarkMapper, never()).insert(any(ConventionScheduleBookmark.class));
    }

    @Test
    void bookmark_newBookmark_insertsRecord() {
        when(scheduleMapper.selectById(5L)).thenReturn(new ConventionSchedule());
        when(bookmarkMapper.selectOne(any())).thenReturn(null);

        service.bookmark(5L, 7L);

        ArgumentCaptor<ConventionScheduleBookmark> captor = ArgumentCaptor.forClass(ConventionScheduleBookmark.class);
        verify(bookmarkMapper).insert(captor.capture());
        assertThat(captor.getValue().getScheduleId()).isEqualTo(5L);
        assertThat(captor.getValue().getUserId()).isEqualTo(7L);
    }

    @Test
    void myBookmarks_noBookmarks_returnsEmptyListWithoutQueryingSchedules() {
        when(bookmarkMapper.selectList(any())).thenReturn(List.of());

        List<ConventionSchedule> result = service.myBookmarks(7L);

        assertThat(result).isEmpty();
        verify(scheduleMapper, never()).selectList(any());
    }

    @Test
    void yearlyRecap_nullOrOutOfRangeYear_usesBusinessTimezoneYear() {
        when(configService.getString(AppTimeService.CONFIG_KEY_BUSINESS_TIMEZONE)).thenReturn("Asia/Shanghai");
        when(checkinMapper.selectCount(any())).thenReturn(3L);
        when(fursuitLogMapper.selectCount(any())).thenReturn(5L);
        when(artworkMapper.selectCount(any())).thenReturn(8L);

        Map<String, Object> recap = service.yearlyRecap(7L, null);

        assertThat(recap)
                .containsEntry("year", 2027)
                .containsEntry("conventionCheckins", 3L)
                .containsEntry("fursuitOutings", 5L)
                .containsEntry("publishedArtworks", 8L);
    }
}
