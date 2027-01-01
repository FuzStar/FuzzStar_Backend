package com.fuzstar.backend.map;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.time.AppTimeService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.AdminMapTakedownResponse;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.BumpCardResponse;
import com.fuzstar.backend.map.repository.MapQueryRepository;
import com.fuzstar.backend.map.repository.MapQueryRepository.BumpStateRow;
import com.fuzstar.backend.map.repository.MapQueryRepository.PlazaViewerRow;
import com.fuzstar.backend.map.service.FriendPlazaService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FriendPlazaServiceTest {

    private JdbcTemplate jdbcTemplate;
    private MapQueryRepository repository;
    private DynamicConfigService configService;
    private AuditLogService auditLogService;
    private FriendPlazaService service;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        repository = mock(MapQueryRepository.class);
        configService = mock(DynamicConfigService.class);
        auditLogService = mock(AuditLogService.class);
        service = new FriendPlazaService(jdbcTemplate, repository, configService, auditLogService, new AppTimeService(configService));
        when(configService.getBoolean("feature.friend_plaza.enabled", true)).thenReturn(true);
        when(configService.getBoolean("feature.friend_match.enabled", true)).thenReturn(true);
        when(configService.getBoolean("map.user.require_email_verified", true)).thenReturn(true);
        when(configService.getInt("map.user.min_account_age_hours", 0)).thenReturn(0);
        when(configService.getInt("map.user.bump_cooldown_hours", 24)).thenReturn(24);
        when(configService.getInt("map.user.max_page_size", 20)).thenReturn(20);
        when(configService.getInt("map.user.max_page_depth", 10)).thenReturn(10);
    }

    @Test
    void bumpShouldEnforceCooldownAndSucceedWhenElapsed() {
        OffsetDateTime recentBump = OffsetDateTime.now(ZoneOffset.UTC).minusHours(1);
        when(repository.findBumpState(10L)).thenReturn(Optional.of(new BumpStateRow(true, recentBump, null)));

        assertThatThrownBy(() -> service.bumpMyCard(10L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RATE_LIMITED);

        OffsetDateTime oldBump = OffsetDateTime.now(ZoneOffset.UTC).minusHours(25);
        when(repository.findBumpState(11L)).thenReturn(Optional.of(new BumpStateRow(true, oldBump, null)));

        BumpCardResponse ok = service.bumpMyCard(11L);
        assertThat(ok.bumped()).isTrue();
        assertThat(ok.nextBumpAvailableAt()).isAfter(ok.bumpedAt());
    }

    @Test
    void plazaShouldRejectUnverifiedEmailViewer() {
        when(repository.findPlazaViewer(12L)).thenReturn(Optional.of(
                new PlazaViewerRow(false, OffsetDateTime.now(ZoneOffset.UTC), null, "310000", "310100", List.of(), "", List.of())));

        assertThatThrownBy(() -> service.listPlaza(12L, null, null, null, null, null, "LATEST", 1, 20))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void hideMinorsShouldPassTrueAndAdultCutoffToRepository() {
        when(configService.getBoolean("map.user.hide_minors_from_adults", false)).thenReturn(true);
        LocalDate adultBirthday = LocalDate.now(ZoneOffset.UTC).minusYears(25);
        when(repository.findPlazaViewer(14L)).thenReturn(Optional.of(
                new PlazaViewerRow(true, OffsetDateTime.now(ZoneOffset.UTC), adultBirthday, "310000", "310100", List.of(), "", List.of())));
        when(repository.findPlazaCandidates(eq(14L), any(), any(), any(), any(), any(),
                anyBoolean(), eq(true), any(LocalDate.class), anyInt(), anyInt()))
                .thenReturn(List.of());

        service.listPlaza(14L, null, null, null, null, null, "LATEST", 1, 20);
        verify(repository).findPlazaCandidates(eq(14L), any(), any(), any(), any(), any(),
                eq(false), eq(true), any(LocalDate.class), eq(21), eq(0));
    }

    @Test
    void adminTakedownShouldDisableCardAndAudit() {
        AdminMapTakedownResponse res = service.adminTakedownUser(1L, 99L, "External spam link", 7);
        assertThat(res.showOnUserMap()).isFalse();
        assertThat(res.suspendedUntil()).isAfter(OffsetDateTime.now(ZoneOffset.UTC));
        verify(auditLogService).record(eq(1L), eq("MAP_CARD_TAKEDOWN"), eq("USER"), eq(99L), any());
    }

    @Test
    void matchingAlgorithmShouldRejectDepthBeyondAntiScrapingLimit() {
        when(repository.findPlazaViewer(13L)).thenReturn(Optional.of(
                new PlazaViewerRow(true, OffsetDateTime.now(ZoneOffset.UTC), null, "310000", "310100", List.of(), "", List.of())));
        assertThatThrownBy(() -> service.listPlaza(13L, null, null, null, null, null, "LATEST", 11, 20))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RATE_LIMITED);
    }
}
