package com.fuzstar.backend;

import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.time.AppTimeService;
import com.fuzstar.backend.compliance.age.mapper.UserAgeProfileMapper;
import com.fuzstar.backend.compliance.age.model.UserAgeProfile;
import com.fuzstar.backend.compliance.web.RobotsTxtController;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.map.dto.CityMapDtos.UpdateMyMapSettingRequest;
import com.fuzstar.backend.map.service.CityMapService;
import com.fuzstar.backend.map.service.FriendPlazaService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Date;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Focused CI integration tests for V40-V42 (city map, friend plaza/matching, business timezone,
 * and fail-closed minor filter), extracted from {@link FuzzStarCiIntegrationTest}.
 */
@SpringBootTest(properties = {"springdoc.api-docs.enabled=true"})
@EnabledIfEnvironmentVariable(named = "CI_INTEGRATION", matches = "true")
class MapAndTimezoneCiIntegrationTest {

    @Autowired
    private UserMapper userMapper;
    @Autowired
    private UserAgeProfileMapper ageProfileMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private DynamicConfigService configService;
    @Autowired
    private AppTimeService timeService;
    @Autowired
    private CityMapService mapService;
    @Autowired
    private FriendPlazaService plazaService;
    @Autowired
    private RobotsTxtController robotsController;

    @Test
    void v40AndV41CityMapsPlazaAndMatchingShouldWork() {
        String s = String.valueOf(System.nanoTime());
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        User u1 = insertCiUser("map_u1_" + s, now);
        User u2 = insertCiUser("map_u2_" + s, now);

        assertThat(robotsController.robotsTxt()).contains("Disallow: /api/v1/community/map/");
        assertThat(mapService.getConventionMap("CN", null, "PUBLISHED", false)).isNotNull();

        var optIn = new UpdateMyMapSettingRequest(
                true, "CN", "310000", "310100", "Weekend furmeet photo walk", List.of("毛毛", "摄影"));
        assertThat(mapService.updateMyMapSetting(u1.getId(), optIn).showOnUserMap()).isTrue();
        assertThat(mapService.updateMyMapSetting(u2.getId(), optIn).showOnUserMap()).isTrue();

        assertThat(mapService.getUserMapCityBubbles("CN", "310000")).isNotEmpty();
        var cityPage = mapService.listCityMembers(u1.getId(), "310100", "毛毛", 1, 20);
        assertThat(cityPage.items()).extracting("userId").contains(u2.getId());

        var plaza = plazaService.listPlaza(u1.getId(), "CN", "310000", "310100", "摄影", null, "LATEST", 1, 20);
        assertThat(plaza.items()).extracting("userId").contains(u2.getId());
        var matches = plazaService.getMatches(u1.getId(), "310100", null, true, 20);
        assertThat(matches.items()).extracting("userId").contains(u2.getId());
        var u2Match = matches.items().stream().filter(i -> i.userId().equals(u2.getId())).findFirst().orElseThrow();
        assertThat(u2Match.matchScore()).isGreaterThan(0);
        assertThat(u2Match.matchReasons()).contains("同城");

        assertThatThrownBy(() -> plazaService.bumpMyCard(u1.getId()))
                .isInstanceOf(BusinessException.class);

        var takedown = plazaService.adminTakedownUser(u1.getId(), u2.getId(), "ci takedown", 7);
        assertThat(takedown.showOnUserMap()).isFalse();
        var afterTakedown = mapService.listCityMembers(u1.getId(), "310100", null, 1, 20);
        assertThat(afterTakedown.items()).extracting("userId").doesNotContain(u2.getId());
    }

    @Test
    void v42AppTimezoneAndFailClosedMinorFilterShouldWork() {
        assertThat(timeService.businessZone().getId()).isEqualTo("Asia/Shanghai");
        assertThat(timeService.utcNow().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(timeService.businessToday()).isNotNull();

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String s = String.valueOf(System.nanoTime());
        User adult = insertCiUser("ci_v42_adult_" + s, now);
        User unknownAge = insertCiUser("ci_v42_null_bday_" + s, now);
        insertAdultProfile(adult.getId());

        jdbcTemplate.update("UPDATE users SET birthday = ? WHERE id = ?",
                Date.valueOf(timeService.businessToday().minusYears(25)), adult.getId());
        jdbcTemplate.update("UPDATE users SET birthday = NULL WHERE id = ?", unknownAge.getId());

        var optIn = new UpdateMyMapSettingRequest(
                true, "CN", "310000", "310100", "Timezone check", List.of("摄影"));
        mapService.updateMyMapSetting(adult.getId(), optIn);
        mapService.updateMyMapSetting(unknownAge.getId(), optIn);

        String prevHide = configService.getString("map.user.hide_minors_from_adults");
        try {
            configService.updateConfig("map.user.hide_minors_from_adults", "true", adult.getId());
            var plaza = plazaService.listPlaza(adult.getId(), "CN", "310000", "310100", "摄影", null, "LATEST", 1, 20);
            assertThat(plaza.items()).extracting("userId").doesNotContain(unknownAge.getId());
            var city = mapService.listCityMembers(adult.getId(), "310100", "摄影", 1, 20);
            assertThat(city.items()).extracting("userId").doesNotContain(unknownAge.getId());
        } finally {
            configService.updateConfig("map.user.hide_minors_from_adults", prevHide == null ? "false" : prevHide, adult.getId());
        }
    }

    private User insertCiUser(String username, OffsetDateTime now) {
        User u = new User();
        u.setUsername(username);
        u.setNickname("CI Map User");
        u.setEmail(username + "@example.com");
        u.setEmailVerified(true);
        u.setBio("");
        u.setPronouns("");
        u.setRegion("");
        u.setCreatorRoles(List.of());
        u.setInterestTags(List.of());
        u.setShowBirthday(false);
        u.setExternalLinks("[]");
        u.setStatus("ACTIVE");
        u.setSecurityVersion(1);
        u.setRole("USER");
        u.setLastLoginAt(now);
        u.setCreatedAt(now);
        u.setUpdatedAt(now);
        userMapper.insert(u);
        return u;
    }

    private void insertAdultProfile(Long userId) {
        UserAgeProfile p = new UserAgeProfile();
        p.setUserId(userId);
        p.setBirthYear(1995);
        p.setBirthMonth(6);
        p.setAgeTier("ADULT");
        p.setTeenModeEnabled(false);
        p.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        ageProfileMapper.insert(p);
    }
}
