package com.fuzstar.backend.common.time;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Separates system instants/dates (always UTC) from user-facing business calendar dates
 * (configured via {@code app.timezone} in {@code system_configs}, default {@code Asia/Shanghai}).
 */
@Service
public class AppTimeService {

    public static final String CONFIG_KEY_BUSINESS_TIMEZONE = "app.timezone";
    public static final ZoneId DEFAULT_BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private static final Logger log = LoggerFactory.getLogger(AppTimeService.class);

    private final DynamicConfigService configService;
    private final Clock utcClock;

    @Autowired
    public AppTimeService(DynamicConfigService configService) {
        this(configService, Clock.systemUTC());
    }

    public AppTimeService(DynamicConfigService configService, Clock utcClock) {
        this.configService = configService;
        this.utcClock = utcClock;
    }

    /** Absolute instant from the underlying clock. */
    public Instant nowInstant() {
        return utcClock.instant();
    }

    /** System timestamp in UTC (for audit logs, expiry instants, persistence). */
    public OffsetDateTime utcNow() {
        return OffsetDateTime.ofInstant(utcClock.instant(), ZoneOffset.UTC);
    }

    /** System calendar date in UTC. */
    public LocalDate utcToday() {
        return LocalDate.ofInstant(utcClock.instant(), ZoneOffset.UTC);
    }

    /** Configured business timezone ({@code app.timezone}), falling back safely to {@code Asia/Shanghai}. */
    public ZoneId businessZone() {
        if (configService == null) {
            return DEFAULT_BUSINESS_ZONE;
        }
        String raw = configService.getString(CONFIG_KEY_BUSINESS_TIMEZONE);
        if (raw == null || raw.isBlank()) {
            return DEFAULT_BUSINESS_ZONE;
        }
        String trimmed = raw.trim();
        try {
            return ZoneId.of(trimmed);
        } catch (DateTimeException ex) {
            log.warn("Invalid {}='{}', falling back to {}", CONFIG_KEY_BUSINESS_TIMEZONE, trimmed, DEFAULT_BUSINESS_ZONE);
            return DEFAULT_BUSINESS_ZONE;
        }
    }

    /** User-facing business calendar date (e.g. daily quota rollover, convention dates, default event date). */
    public LocalDate businessToday() {
        return LocalDate.ofInstant(utcClock.instant(), businessZone());
    }

    /** User-facing business wall-clock time (e.g. minor curfew checks, quiet hours / DND). */
    public LocalTime businessNowTime() {
        return LocalTime.ofInstant(utcClock.instant(), businessZone());
    }

    /** Minor check evaluated against the configured business calendar date. */
    public boolean isMinor(LocalDate birthday) {
        return birthday != null && Period.between(birthday, businessToday()).getYears() < 18;
    }
}
