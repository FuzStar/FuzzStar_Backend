package com.fuzstar.backend.common.time;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AppTimeServiceTest {

    @Test
    void utcTodayAndBusinessTodayShouldDifferAcrossMidnightBoundary() {
        // 2026-12-31T18:00:00Z is 2026-12-31 in UTC, but 2027-01-01T02:00:00 in Asia/Shanghai
        Clock fixed = Clock.fixed(Instant.parse("2026-12-31T18:00:00Z"), ZoneOffset.UTC);
        DynamicConfigService config = mock(DynamicConfigService.class);
        when(config.getString(AppTimeService.CONFIG_KEY_BUSINESS_TIMEZONE)).thenReturn("Asia/Shanghai");

        AppTimeService time = new AppTimeService(config, fixed);

        assertThat(time.utcToday()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(time.businessToday()).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(time.utcNow().getOffset()).isEqualTo(ZoneOffset.UTC);
        // Someone born 2009-01-01 turns 18 on 2027-01-01 in Asia/Shanghai
        assertThat(time.isMinor(LocalDate.of(2009, 1, 1))).isFalse();
        assertThat(time.isMinor(LocalDate.of(2009, 1, 2))).isTrue();
    }

    @Test
    void invalidTimezoneShouldFallbackToAsiaShanghai() {
        Clock fixed = Clock.fixed(Instant.parse("2026-12-31T18:00:00Z"), ZoneOffset.UTC);
        DynamicConfigService config = mock(DynamicConfigService.class);
        when(config.getString(AppTimeService.CONFIG_KEY_BUSINESS_TIMEZONE)).thenReturn("Invalid/Zone");

        AppTimeService time = new AppTimeService(config, fixed);

        assertThat(time.businessZone()).isEqualTo(ZoneId.of("Asia/Shanghai"));
        assertThat(time.businessToday()).isEqualTo(LocalDate.of(2027, 1, 1));
    }

    @Test
    void nullBirthdayShouldNotCrashIsMinorHelper() {
        Clock fixed = Clock.fixed(Instant.parse("2026-12-31T18:00:00Z"), ZoneOffset.UTC);
        DynamicConfigService config = mock(DynamicConfigService.class);
        AppTimeService time = new AppTimeService(config, fixed);
        assertThat(time.isMinor(null)).isFalse();
    }
}
