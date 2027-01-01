package com.fuzstar.backend.map.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.time.AppTimeService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.map.dto.CityMapDtos.ConventionCityCluster;
import com.fuzstar.backend.map.dto.CityMapDtos.ConventionMapItem;
import com.fuzstar.backend.map.dto.CityMapDtos.MyMapSettingResponse;
import com.fuzstar.backend.map.dto.CityMapDtos.UpdateMyMapSettingRequest;
import com.fuzstar.backend.map.dto.CityMapDtos.UserCityBubble;
import com.fuzstar.backend.map.dto.CityMapDtos.UserCityMemberPage;
import com.fuzstar.backend.map.dto.CityMapDtos.UserMapCard;
import com.fuzstar.backend.map.repository.MapQueryRepository;
import com.fuzstar.backend.map.repository.MapQueryRepository.CityBubbleRow;
import com.fuzstar.backend.map.repository.MapQueryRepository.CityMemberRow;
import com.fuzstar.backend.map.repository.MapQueryRepository.ConventionRow;
import com.fuzstar.backend.map.repository.MapQueryRepository.MyMapSettingRow;
import com.fuzstar.backend.map.repository.MapQueryRepository.UserSuspensionRow;
import com.fuzstar.backend.map.repository.MapQueryRepository.ViewerEligibilityRow;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway.Decision;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway.SafetyCheckResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * V40 city-level convention map and restricted opt-in friend-finding map.
 * - Conventions are strictly city-level (no exact venue coordinates).
 * - User map is opt-in (default OFF for everyone including minors) with strict anti-scraping limits.
 */
@Service
public class CityMapService {

    static final String MINOR_SAFETY_NOTICE =
            "未成年人默认关闭地图展示。若你主动开启，仅会展示你选择的市级代码与简短标签；请勿在宣言中填写真实姓名、学校、详细住址或站外联系方式。";
    static final String ADULT_SAFETY_NOTICE =
            "地图仅展示市级代码与自愿公开的扩列信息，不会读取定位或 IP；请勿在宣言中留下详细住址或站外导流信息。";

    private static final Pattern EXTERNAL_CONTACT_PATTERN = Pattern.compile(
            "(?i)(https?://|www\\.|\\bqq\\b|wechat|wxid|weixin|telegram|t\\.me/|discord\\.gg|微信号|加微信|加v|扣扣|企鹅号)");
    private static final Pattern DIGIT_CONTACT_PATTERN = Pattern.compile("(?<!\\d)(\\d{6,12})(?!\\d)");
    private static final Pattern DATE_LIKE_PATTERN = Pattern.compile("^(19|20)\\d{2}(0[1-9]|1[0-2])(0[1-9]|[12]\\d|3[01])$");

    private final JdbcTemplate jdbcTemplate;
    private final MapQueryRepository mapQueryRepository;
    private final DynamicConfigService configService;
    private final AppTimeService appTimeService;
    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;
    private final ContentSafetyGateway contentSafetyGateway;

    public CityMapService(JdbcTemplate jdbcTemplate,
                          MapQueryRepository mapQueryRepository,
                          DynamicConfigService configService,
                          AppTimeService appTimeService,
                          ContentSafetyGateway contentSafetyGateway) {
        this.jdbcTemplate = jdbcTemplate;
        this.mapQueryRepository = mapQueryRepository;
        this.configService = configService;
        this.appTimeService = appTimeService;
        this.contentSafetyGateway = contentSafetyGateway;
    }

    public List<ConventionCityCluster> getConventionMap(String countryCode, String provinceCode,
                                                        String statusFilter, boolean upcomingOnly) {
        if (!configService.getBoolean("feature.convention_map.enabled", true)) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Convention map is disabled");
        }
        String status = (statusFilter == null || statusFilter.isBlank()) ? "PUBLISHED"
                : statusFilter.trim().toUpperCase(Locale.ROOT);
        if (!List.of("PUBLISHED", "ARCHIVED").contains(status)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported status filter");
        }
        LocalDate today = appTimeService.businessToday();
        List<ConventionRow> rows = mapQueryRepository.findConventions(
                status, countryCode, provinceCode, upcomingOnly, today);

        Map<String, MutableCluster> grouped = new LinkedHashMap<>();
        for (ConventionRow r : rows) {
            String groupKey = r.countryCode() + "|" + r.provinceCode() + "|" + (r.cityCode().isEmpty() ? r.city() : r.cityCode());
            MutableCluster bucket = grouped.computeIfAbsent(groupKey,
                    k -> new MutableCluster(r.countryCode(), r.provinceCode(), r.cityCode(), r.city()));
            bucket.items.add(new ConventionMapItem(
                    r.id(), r.slug(), r.name(), r.city(),
                    r.startDate(), r.endDate(), r.status(), r.checkinCount()
            ));
            bucket.totalCheckins += r.checkinCount();
            if (r.endDate() != null && !r.endDate().isBefore(today)) {
                bucket.upcomingCount++;
            }
        }
        List<ConventionCityCluster> result = new ArrayList<>(grouped.size());
        for (MutableCluster m : grouped.values()) {
            result.add(new ConventionCityCluster(
                    m.countryCode, m.provinceCode, m.cityCode, m.cityName,
                    m.items.size(), m.upcomingCount, m.totalCheckins, m.items
            ));
        }
        return result;
    }

    public List<UserCityBubble> getUserMapCityBubbles(String countryCode, String provinceCode) {
        assertUserMapEnabled();
        List<CityBubbleRow> rows = mapQueryRepository.findUserCityBubbles(countryCode, provinceCode);
        List<UserCityBubble> out = new ArrayList<>(rows.size());
        for (CityBubbleRow r : rows) {
            out.add(new UserCityBubble(r.countryCode(), r.provinceCode(), r.cityCode(), r.memberCount()));
        }
        return out;
    }

    public UserCityMemberPage listCityMembers(Long viewerUserId, String rawCityCode, String tag,
                                              int requestedPage, int requestedSize) {
        assertUserMapEnabled();
        if (viewerUserId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Authentication required");
        }
        String cityCode = normalizeCode(rawCityCode);
        if (cityCode.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "cityCode is required");
        }
        int maxPageSize = Math.max(1, Math.min(50, configService.getInt("map.user.max_page_size", 20)));
        int maxPageDepth = Math.max(1, Math.min(20, configService.getInt("map.user.max_page_depth", 10)));
        int page = Math.max(1, requestedPage);
        int size = Math.max(1, Math.min(maxPageSize, requestedSize));
        if (page > maxPageDepth) {
            throw new BusinessException(ErrorCode.RATE_LIMITED,
                    "Page depth exceeds anti-scraping limit (" + maxPageDepth + ")");
        }
        enforceViewerEligibility(viewerUserId);
        enforceDailyCityBrowseLimit(viewerUserId, cityCode);

        boolean hideMinors = configService.getBoolean("map.user.hide_minors_from_adults", false)
                && !isViewerMinor(viewerUserId);
        LocalDate adultCutoff = appTimeService.businessToday().minusYears(18);
        int offset = (page - 1) * size;

        List<CityMemberRow> rows = mapQueryRepository.findCityMembers(
                viewerUserId, cityCode, tag, hideMinors, adultCutoff, size + 1, offset);
        boolean hasMore = rows.size() > size;
        int take = Math.min(rows.size(), size);
        List<UserMapCard> items = new ArrayList<>(take);
        for (int i = 0; i < take; i++) {
            CityMemberRow r = rows.get(i);
            items.add(new UserMapCard(
                    r.userId(), r.username(), r.nickname(), r.avatarMediaId(), r.cityCode(),
                    r.primaryFursonaName(), r.primaryFursonaSpecies(), r.mapTagline(), r.mapTags()
            ));
        }
        return new UserCityMemberPage(cityCode, page, size, hasMore && page < maxPageDepth, items);
    }

    public MyMapSettingResponse getMyMapSetting(Long userId) {
        MyMapSettingRow r = mapQueryRepository.findMyMapSetting(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "User not found"));
        boolean minor = appTimeService.isMinor(r.birthday());
        return new MyMapSettingResponse(
                r.showOnUserMap(), r.countryCode(), r.provinceCode(), r.cityCode(),
                r.mapTagline(), r.mapTags(), minor,
                minor ? MINOR_SAFETY_NOTICE : ADULT_SAFETY_NOTICE
        );
    }

    @Transactional
    public MyMapSettingResponse updateMyMapSetting(Long userId, UpdateMyMapSettingRequest req) {
        assertUserMapEnabled();
        String countryCode = (req.countryCode() == null || req.countryCode().isBlank())
                ? "CN" : req.countryCode().trim().toUpperCase(Locale.ROOT);
        String provinceCode = normalizeCode(req.provinceCode());
        String cityCode = normalizeCode(req.cityCode());

        UserSuspensionRow userRow = mapQueryRepository.findUserBirthdayAndSuspension(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "User not found"));
        if (req.showOnUserMap() && userRow.suspendedUntil() != null
                && userRow.suspendedUntil().isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "Map visibility is suspended until " + userRow.suspendedUntil());
        }
        boolean minor = appTimeService.isMinor(userRow.birthday());
        if (req.showOnUserMap() && minor && !configService.getBoolean("map.user.minor_allow_self_opt_in", true)) {
            throw new BusinessException(ErrorCode.AGE_RESTRICTED, "Minor opt-in to map is currently disabled by policy");
        }
        if (req.showOnUserMap() && cityCode.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "cityCode is required when enabling map visibility");
        }

        int maxTaglineLen = Math.max(10, Math.min(120, configService.getInt("map.user.tagline_max_length", 80)));
        String tagline = req.mapTagline() == null ? "" : req.mapTagline().trim();
        if (tagline.length() > maxTaglineLen) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "mapTagline exceeds max length " + maxTaglineLen);
        }
        if (!tagline.isEmpty()) {
            assertSafeMapText(tagline);
        }

        int maxTags = Math.max(1, Math.min(10, configService.getInt("map.user.max_tags", 5)));
        List<String> cleanTags = new ArrayList<>();
        if (req.mapTags() != null) {
            for (String raw : req.mapTags()) {
                if (raw == null || raw.isBlank()) {
                    continue;
                }
                String t = raw.trim();
                if (t.length() > 24) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Tag exceeds 24 characters");
                }
                assertSafeMapText(t);
                if (!cleanTags.contains(t)) {
                    cleanTags.add(t);
                }
            }
        }
        if (cleanTags.size() > maxTags) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many map tags (max " + maxTags + ")");
        }

        jdbcTemplate.update(
                "UPDATE users SET country_code = ?, province_code = ?, city_code = ?, updated_at = NOW() WHERE id = ?",
                countryCode, provinceCode, cityCode, userId);

        String pgArrayLiteral = toPgTextArray(cleanTags);
        jdbcTemplate.update("""
                INSERT INTO user_privacy_settings (user_id, show_on_user_map, map_tagline, map_tags, map_bumped_at, map_updated_at, updated_at)
                VALUES (?, ?, ?, ?::text[], CASE WHEN ? THEN NOW() ELSE NULL END, NOW(), NOW())
                ON CONFLICT (user_id) DO UPDATE SET
                    show_on_user_map = EXCLUDED.show_on_user_map,
                    map_tagline = EXCLUDED.map_tagline,
                    map_tags = EXCLUDED.map_tags,
                    map_bumped_at = CASE
                        WHEN user_privacy_settings.show_on_user_map = FALSE AND EXCLUDED.show_on_user_map = TRUE
                            THEN COALESCE(user_privacy_settings.map_bumped_at, NOW())
                        ELSE user_privacy_settings.map_bumped_at
                    END,
                    map_updated_at = NOW(),
                    updated_at = NOW()
                """, userId, req.showOnUserMap(), tagline, pgArrayLiteral, req.showOnUserMap());

        return new MyMapSettingResponse(
                req.showOnUserMap(), countryCode, provinceCode, cityCode, tagline, cleanTags, minor,
                minor ? MINOR_SAFETY_NOTICE : ADULT_SAFETY_NOTICE
        );
    }

    private void assertUserMapEnabled() {
        if (!configService.getBoolean("feature.user_map.enabled", true)) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "User map is disabled");
        }
    }

    private void enforceDailyCityBrowseLimit(Long viewerUserId, String cityCode) {
        if (redisTemplate == null) {
            return;
        }
        int maxCities = Math.max(1, configService.getInt("map.user.max_cities_per_day", 10));
        String key = "fs:map:cities:" + appTimeService.businessToday() + ":" + viewerUserId;
        Boolean isMember = redisTemplate.opsForSet().isMember(key, cityCode);
        if (Boolean.TRUE.equals(isMember)) {
            return;
        }
        Long currentSize = redisTemplate.opsForSet().size(key);
        if (currentSize != null && currentSize >= maxCities) {
            throw new BusinessException(ErrorCode.RATE_LIMITED,
                    "Daily unique city browse limit exceeded (" + maxCities + ")");
        }
        redisTemplate.opsForSet().add(key, cityCode);
        redisTemplate.expire(key, Duration.ofHours(25));
    }

    private void enforceViewerEligibility(Long viewerUserId) {
        boolean requireVerified = configService.getBoolean("map.user.require_email_verified", true);
        int minAgeHours = Math.max(0, configService.getInt("map.user.min_account_age_hours", 0));
        if (!requireVerified && minAgeHours == 0) {
            return;
        }
        ViewerEligibilityRow row = mapQueryRepository.findViewerEligibility(viewerUserId).orElse(null);
        if (row == null) {
            return;
        }
        if (requireVerified && !row.emailVerified()) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "Verify your email before browsing city member lists");
        }
        if (minAgeHours > 0 && row.createdAt() != null
                && row.createdAt().plusHours(minAgeHours).isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "Account must be at least " + minAgeHours + " hours old to browse city member lists");
        }
    }

    private boolean isViewerMinor(Long viewerUserId) {
        return mapQueryRepository.findUserBirthday(viewerUserId)
                .map(appTimeService::isMinor)
                .orElse(false);
    }

    private void assertSafeMapText(String text) {
        if (configService.getBoolean("map.user.block_external_contacts", true)) {
            if (EXTERNAL_CONTACT_PATTERN.matcher(text).find()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "Links and external contact numbers are not allowed on map cards");
            }
            java.util.regex.Matcher dm = DIGIT_CONTACT_PATTERN.matcher(text);
            while (dm.find()) {
                String digits = dm.group(1);
                if (!DATE_LIKE_PATTERN.matcher(digits).matches()) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                            "Contact numbers are not allowed on map cards");
                }
            }
        }
        if (contentSafetyGateway != null) {
            SafetyCheckResult check = contentSafetyGateway.checkText(text);
            if (check != null && check.decision() == Decision.BLOCK) {
                throw new BusinessException(ErrorCode.CONTENT_BLOCKED, "Map text violates community guidelines");
            }
        }
    }

    private static String normalizeCode(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }

    private static String toPgTextArray(List<String> items) {
        if (items.isEmpty()) {
            return "{}";
        }
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            String escaped = items.get(i).replace("\\", "\\\\").replace("\"", "\\\"");
            sb.append('"').append(escaped).append('"');
        }
        sb.append('}');
        return sb.toString();
    }

    private static final class MutableCluster {
        final String countryCode;
        final String provinceCode;
        final String cityCode;
        final String cityName;
        int upcomingCount;
        long totalCheckins;
        final List<ConventionMapItem> items = new ArrayList<>();

        MutableCluster(String countryCode, String provinceCode, String cityCode, String cityName) {
            this.countryCode = countryCode;
            this.provinceCode = provinceCode;
            this.cityCode = cityCode;
            this.cityName = cityName;
        }
    }
}
