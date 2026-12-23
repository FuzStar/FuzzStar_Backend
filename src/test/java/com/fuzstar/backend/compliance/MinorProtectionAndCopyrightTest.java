package com.fuzstar.backend.compliance;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.compliance.age.SelfDeclaredAgeGateway;
import com.fuzstar.backend.compliance.age.mapper.UserAgeProfileMapper;
import com.fuzstar.backend.compliance.age.model.UserAgeProfile;
import com.fuzstar.backend.compliance.age.service.MinorProtectionService;
import com.fuzstar.backend.compliance.copyright.mapper.CopyrightTakedownMapper;
import com.fuzstar.backend.compliance.copyright.model.CopyrightTakedown;
import com.fuzstar.backend.compliance.copyright.service.CopyrightTakedownService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MinorProtectionAndCopyrightTest {

    @Test
    void minorProtectionShouldGateUnderageAndEnforceTeenModeCurfew() {
        UserAgeProfileMapper mapper = mock(UserAgeProfileMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        AuditLogService audit = mock(AuditLogService.class);
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

        when(cfg.getInt("compliance.minor.min_age_years")).thenReturn(14);
        when(cfg.getInt("compliance.minor.adult_age_years")).thenReturn(18);
        when(cfg.getString("compliance.age_verification.provider")).thenReturn("SELF_DECLARED");
        when(cfg.getBoolean("compliance.minor.curfew_enabled")).thenReturn(true);
        when(cfg.getInt("compliance.minor.curfew_start_hour")).thenReturn(22);
        when(cfg.getInt("compliance.minor.curfew_end_hour")).thenReturn(6);

        MinorProtectionService svc = new MinorProtectionService(
                mapper, cfg, encoder, audit, List.of(new SelfDeclaredAgeGateway()));

        int tooYoungYear = YearMonth.now().getYear() - 10;
        assertThatThrownBy(() -> svc.declareBirthYearMonth(1L, tooYoungYear, 1, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.AGE_RESTRICTED);

        int minorYear = YearMonth.now().getYear() - 16;
        UserAgeProfile minor = svc.declareBirthYearMonth(2L, minorYear, 1, null);
        assertThat(minor.getAgeTier()).isEqualTo("MINOR");
        assertThat(minor.getLockedAt()).isNotNull();

        when(mapper.selectById(2L)).thenReturn(minor);
        assertThat(svc.isCurfewActive(2L, LocalTime.of(23, 15))).isTrue();
        assertThat(svc.isCurfewActive(2L, LocalTime.of(14, 0))).isFalse();

        // Teen mode PIN lock
        UserAgeProfile teen = svc.enableTeenMode(2L, "1234");
        assertThat(teen.getTeenModeEnabled()).isTrue();
        when(mapper.selectById(2L)).thenReturn(teen);
        assertThatThrownBy(() -> svc.disableTeenMode(2L, "9999"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_CREDENTIALS);
        UserAgeProfile disabled = svc.disableTeenMode(2L, "1234");
        assertThat(disabled.getTeenModeEnabled()).isFalse();
    }

    @Test
    void copyrightTakedownAndCounterNoticeFlowShouldTransitionCleanly() {
        CopyrightTakedownMapper mapper = mock(CopyrightTakedownMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        AuditLogService audit = mock(AuditLogService.class);
        when(cfg.getBoolean("compliance.copyright.enabled")).thenReturn(true);

        CopyrightTakedownService svc = new CopyrightTakedownService(mapper, cfg, audit);
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        Artwork artwork = new Artwork();
        artwork.setId(777L);
        artwork.setAuthorUserId(20L);
        when(artworkMapper.selectById(777L)).thenReturn(artwork);
        ReflectionTestUtils.setField(svc, "artworkMapper", artworkMapper);
        CopyrightTakedown claim = svc.submitClaim(
                10L, "Fox Artist", "artist@example.com", "ARTWORK", 777L,
                "https://orig.example/1", List.of(100L), "This is my original artwork");
        claim.setId(88L);
        assertThat(claim.getStatus()).isEqualTo("PENDING");

        when(mapper.selectById(88L)).thenReturn(claim);
        CopyrightTakedown applied = svc.reviewClaim(88L, 2L, true, "Confirmed");
        assertThat(applied.getStatus()).isEqualTo("TAKEDOWN_APPLIED");

        assertThatThrownBy(() -> svc.submitCounterNotice(88L, 30L, "Unrelated user"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        CopyrightTakedown countered = svc.submitCounterNotice(88L, 20L, "Licensed by author");
        assertThat(countered.getStatus()).isEqualTo("COUNTER_NOTICE_FILED");

        CopyrightTakedown restored = svc.restoreContent(88L, 2L, "Verified license");
        assertThat(restored.getStatus()).isEqualTo("RESTORED");
    }
}
