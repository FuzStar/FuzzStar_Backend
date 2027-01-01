package com.fuzstar.backend.security.device;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.OffsetDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceSecurityServiceTest {

    @Mock
    private JdbcTemplate jdbcTemplate;
    @Mock
    private DynamicConfigService configService;
    @InjectMocks
    private DeviceSecurityService service;

    @Test
    void labelDevice_ownedSession_trimsAndReturnsUpdatedLabel() {
        when(jdbcTemplate.update(anyString(), eq("MacBook Pro"), eq("fam-1"), eq(42L))).thenReturn(1);

        Map<String, Object> result = service.labelDevice(42L, "fam-1", "  MacBook Pro  ");

        assertThat(result)
                .containsEntry("familyId", "fam-1")
                .containsEntry("deviceLabel", "MacBook Pro");
    }

    @Test
    void labelDevice_missingOrForeignSession_throwsNotFound() {
        when(jdbcTemplate.update(anyString(), eq("Phone"), eq("fam-other"), eq(42L))).thenReturn(0);

        assertThatThrownBy(() -> service.labelDevice(42L, "fam-other", "Phone"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void trustDevice_enabled_setsFutureTrustedUntilFromConfig() {
        when(configService.getInt("security.device.trusted_days", 30)).thenReturn(14);
        when(jdbcTemplate.update(anyString(), any(OffsetDateTime.class), eq("fam-1"), eq(42L))).thenReturn(1);

        Map<String, Object> result = service.trustDevice(42L, "fam-1", true);

        assertThat(result)
                .containsEntry("familyId", "fam-1")
                .containsEntry("trusted", true);
        assertThat((String) result.get("trustedUntil")).isNotBlank();
    }

    @Test
    void trustDevice_disabled_clearsTrustedUntil() {
        when(configService.getInt("security.device.trusted_days", 30)).thenReturn(30);
        when(jdbcTemplate.update(anyString(), isNull(), eq("fam-1"), eq(42L))).thenReturn(1);

        Map<String, Object> result = service.trustDevice(42L, "fam-1", false);

        assertThat(result)
                .containsEntry("familyId", "fam-1")
                .containsEntry("trusted", false)
                .containsEntry("trustedUntil", "");
    }

    @Test
    void trustDevice_missingOrForeignSession_throwsNotFound() {
        when(configService.getInt("security.device.trusted_days", 30)).thenReturn(30);
        when(jdbcTemplate.update(anyString(), any(OffsetDateTime.class), eq("fam-missing"), eq(42L))).thenReturn(0);

        assertThatThrownBy(() -> service.trustDevice(42L, "fam-missing", true))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }
}
