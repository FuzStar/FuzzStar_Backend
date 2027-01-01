package com.fuzstar.backend.map;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.time.AppTimeService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.map.dto.CityMapDtos.ConventionCityCluster;
import com.fuzstar.backend.map.dto.CityMapDtos.MyMapSettingResponse;
import com.fuzstar.backend.map.dto.CityMapDtos.UpdateMyMapSettingRequest;
import com.fuzstar.backend.map.service.CityMapService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CityMapServiceTest {

    private JdbcTemplate jdbcTemplate;
    private DynamicConfigService configService;
    private CityMapService service;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        configService = mock(DynamicConfigService.class);
        service = new CityMapService(jdbcTemplate, configService, new AppTimeService(configService));
        when(configService.getBoolean("feature.convention_map.enabled", true)).thenReturn(true);
        when(configService.getBoolean("feature.user_map.enabled", true)).thenReturn(true);
        when(configService.getBoolean("map.user.minor_allow_self_opt_in", true)).thenReturn(true);
        when(configService.getInt("map.user.max_page_size", 20)).thenReturn(20);
        when(configService.getInt("map.user.max_page_depth", 10)).thenReturn(10);
        when(configService.getInt("map.user.max_cities_per_day", 10)).thenReturn(10);
        when(configService.getInt("map.user.tagline_max_length", 80)).thenReturn(80);
        when(configService.getInt("map.user.max_tags", 5)).thenReturn(5);
        when(configService.getBoolean("map.user.block_external_contacts", true)).thenReturn(true);
        when(configService.getBoolean("map.user.require_email_verified", true)).thenReturn(false);
        when(configService.getInt("map.user.min_account_age_hours", 0)).thenReturn(0);
        when(configService.getBoolean("map.user.hide_minors_from_adults", false)).thenReturn(false);
    }

    @Test
    void conventionMapShouldGroupByCityWithoutCoordinates() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(
                Map.ofEntries(
                        Map.entry("id", 1L), Map.entry("slug", "con-sh-1"), Map.entry("name", "Shanghai FurFest"),
                        Map.entry("city", "上海"), Map.entry("country_code", "CN"), Map.entry("province_code", "310000"),
                        Map.entry("city_code", "310100"), Map.entry("start_date", Date.valueOf(tomorrow)),
                        Map.entry("end_date", Date.valueOf(tomorrow.plusDays(1))), Map.entry("status", "PUBLISHED"),
                        Map.entry("checkin_count", 12L)),
                Map.ofEntries(
                        Map.entry("id", 2L), Map.entry("slug", "con-sh-2"), Map.entry("name", "Shanghai Winter Meet"),
                        Map.entry("city", "上海"), Map.entry("country_code", "CN"), Map.entry("province_code", "310000"),
                        Map.entry("city_code", "310100"), Map.entry("start_date", Date.valueOf(LocalDate.now().minusDays(30))),
                        Map.entry("end_date", Date.valueOf(LocalDate.now().minusDays(28))), Map.entry("status", "PUBLISHED"),
                        Map.entry("checkin_count", 5L))
        ));

        List<ConventionCityCluster> clusters = service.getConventionMap("CN", "310000", "PUBLISHED", false);
        assertThat(clusters).hasSize(1);
        ConventionCityCluster sh = clusters.getFirst();
        assertThat(sh.cityCode()).isEqualTo("310100");
        assertThat(sh.conventionCount()).isEqualTo(2);
        assertThat(sh.upcomingCount()).isEqualTo(1);
        assertThat(sh.totalCheckins()).isEqualTo(17L);
    }

    @Test
    void minorSelfOptInShouldSucceedWithSafetyNoticeOrBlockWhenConfigDisabled() {
        LocalDate minorBirthday = LocalDate.now().minusYears(15);
        when(jdbcTemplate.queryForList(anyString(), org.mockito.ArgumentMatchers.eq(7L)))
                .thenReturn(List.of(Map.of("birthday", Date.valueOf(minorBirthday))));

        UpdateMyMapSettingRequest req = new UpdateMyMapSettingRequest(
                true, "CN", "310000", "310100", "周末约拍", List.of("毛毛", "摄影"));

        MyMapSettingResponse ok = service.updateMyMapSetting(7L, req);
        assertThat(ok.showOnUserMap()).isTrue();
        assertThat(ok.minorAccount()).isTrue();
        assertThat(ok.safetyNotice()).contains("未成年人默认关闭");

        when(configService.getBoolean("map.user.minor_allow_self_opt_in", true)).thenReturn(false);
        assertThatThrownBy(() -> service.updateMyMapSetting(7L, req))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.AGE_RESTRICTED);
    }

    @Test
    void externalContactsShouldBeRejectedInMapTagline() {
        when(jdbcTemplate.queryForList(anyString(), org.mockito.ArgumentMatchers.eq(8L)))
                .thenReturn(List.of(Map.of("birthday", Date.valueOf(LocalDate.now().minusYears(22)))));

        UpdateMyMapSettingRequest spamReq = new UpdateMyMapSettingRequest(
                true, "CN", "310000", "310100", "加微信 wxid_12345 扩列", List.of("扩列"));

        assertThatThrownBy(() -> service.updateMyMapSetting(8L, spamReq))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void antiScrapingShouldRejectUnauthenticatedDeepPagesAndDailyCityOverflow() {
        assertThatThrownBy(() -> service.listCityMembers(null, "310100", null, 1, 20))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.UNAUTHORIZED);

        assertThatThrownBy(() -> service.listCityMembers(9L, "310100", null, 11, 20))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RATE_LIMITED);

        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        SetOperations<String, String> setOps = mock(SetOperations.class);
        when(redis.opsForSet()).thenReturn(setOps);
        when(setOps.isMember(anyString(), any(Object.class))).thenReturn(false);
        when(setOps.size(anyString())).thenReturn(10L);
        ReflectionTestUtils.setField(service, "redisTemplate", redis);

        assertThatThrownBy(() -> service.listCityMembers(9L, "440100", null, 1, 20))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RATE_LIMITED);
    }
}
