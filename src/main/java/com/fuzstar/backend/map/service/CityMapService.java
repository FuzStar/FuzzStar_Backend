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
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway.Decision;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway.SafetyCheckResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.sql.Date;
import java.time.Duration;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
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
    private final DynamicConfigService configService;
    private final AppTimeService appTimeService;
    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;
    @Autowired(required = false)
    private ContentSafetyGateway contentSafetyGateway;

    public CityMapService(JdbcTemplate jdbcTemplate,
                          DynamicConfigService configService,
                          AppTimeService appTimeService) {
        this.jdbcTemplate = jdbcTemplate;
        this.configService = configService;
        this.appTimeService = appTimeService;
    }

    public List<ConventionCityCluster> getConventionMap(String countryCode, String provinceCode,
                                                        String statusFilter, boolean upcomingOnly) {
        if (!configService.getBoolean("feature.convention_map.enabled", true)) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Convention map is disabled");
        }
        StringBuilder sql = new StringBuilder("""
                SELECT c.id, c.slug, c.name, c.city, c.country_code, c.province_code, c.city_code,
                       c.start_date, c.end_date, c.status,
                       (SELECT COUNT(*) FROM convention_checkins cc WHERE cc.convention_id = c.id) AS checkin_count
                FROM conventions c
                WHERE c.map_visible = TRUE
                  AND c.status = ?
                """);
        List<Object> params = new ArrayList<>();
        String status = (statusFilter == null || statusFilter.isBlank()) ? "PUBLISHED"
                : statusFilter.trim().toUpperCase(Locale.ROOT);
        if (!List.of("PUBLISHED", "ARCHIVED").contains(status)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported status filter");
        }
        params.add(status);
        if (countryCode != null && !countryCode.isBlank()) {
            sql.append(" AND c.country_code = ?");
            params.add(countryCode.trim().toUpperCase(Locale.ROOT));
        }
        if (provinceCode != null && !provinceCode.isBlank()) {
            sql.append(" AND c.province_code = ?");
            params.add(provinceCode.trim().toUpperCase(Locale.ROOT));
        }
        if (upcomingOnly) {
            sql.append(" AND c.end_date >= CURRENT_DATE");
        }
        sql.append(" ORDER BY c.start_date DESC LIMIT 500");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        LocalDate today = appTimeService.businessToday();
        Map<String, MutableCluster> grouped = new LinkedHashMap<>();
        for (Map<String, Object> r : rows) {
            String cc = str(r.get("country_code"), "CN");
            String pc = str(r.get("province_code"), "");
            String cityName = str(r.get("city"), "");
            String cityCode = str(r.get("city_code"), "");
            String groupKey = cc + "|" + pc + "|" + (cityCode.isEmpty() ? cityName : cityCode);
            MutableCluster bucket = grouped.computeIfAbsent(groupKey,
                    k -> new MutableCluster(cc, pc, cityCode, cityName));
            LocalDate startDate = toLocalDate(r.get("start_date"));
            LocalDate endDate = toLocalDate(r.get("end_date"));
            long checkins = r.get("checkin_count") instanceof Number n ? n.longValue() : 0L;
            bucket.items.add(new ConventionMapItem(
                    ((Number) r.get("id")).longValue(),
                    str(r.get("slug"), ""),
                    str(r.get("name"), ""),
                    cityName,
                    startDate,
                    endDate,
                    str(r.get("status"), ""),
                    checkins
            ));
            bucket.totalCheckins += checkins;
            if (endDate != null && !endDate.isBefore(today)) {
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
        StringBuilder sql = new StringBuilder("""
                SELECT u.country_code, u.province_code, u.city_code, COUNT(*) AS member_count
                FROM users u
                INNER JOIN user_privacy_settings p ON p.user_id = u.id
                WHERE p.show_on_user_map = TRUE
                  AND (p.map_suspended_until IS NULL OR p.map_suspended_until <= NOW())
                  AND p.profile_visibility = 'PUBLIC'
                  AND u.status = 'ACTIVE'
                  AND u.deleted_at IS NULL
                  AND u.city_code <> ''
                """);
        List<Object> params = new ArrayList<>();
        if (countryCode != null && !countryCode.isBlank()) {
            sql.append(" AND u.country_code = ?");
            params.add(countryCode.trim().toUpperCase(Locale.ROOT));
        }
        if (provinceCode != null && !provinceCode.isBlank()) {
            sql.append(" AND u.province_code = ?");
            params.add(provinceCode.trim().toUpperCase(Locale.ROOT));
        }
        sql.append(" GROUP BY u.country_code, u.province_code, u.city_code ORDER BY member_count DESC LIMIT 400");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        List<UserCityBubble> out = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            out.add(new UserCityBubble(
                    str(r.get("country_code"), "CN"),
                    str(r.get("province_code"), ""),
                    str(r.get("city_code"), ""),
                    r.get("member_count") instanceof Number n ? n.longValue() : 0L
            ));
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
        int maxPageDepth = Math.max(1, configService.getInt("map.user.max_page_depth", 10));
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
        int offset = (page - 1) * size;
        int fetchLimit = size + 1;
        StringBuilder sql = new StringBuilder("""
                SELECT u.id AS user_id, u.username, u.nickname, u.avatar_media_id, u.city_code,
                       f.name AS primary_fursona_name, f.species AS primary_fursona_species,
                       p.map_tagline, p.map_tags
                FROM users u
                INNER JOIN user_privacy_settings p ON p.user_id = u.id
                LEFT JOIN fursonas f ON f.id = u.primary_fursona_id AND f.deleted_at IS NULL AND f.visibility = 'PUBLIC'
                WHERE p.show_on_user_map = TRUE
                  AND (p.map_suspended_until IS NULL OR p.map_suspended_until <= NOW())
                  AND p.profile_visibility = 'PUBLIC'
                  AND u.status = 'ACTIVE'
                  AND u.deleted_at IS NULL
                  AND u.city_code = ?
                  AND NOT EXISTS (
                      SELECT 1 FROM user_blocks b
                      WHERE (b.blocker_id = ? AND b.blocked_id = u.id)
                         OR (b.blocker_id = u.id AND b.blocked_id = ?)
                  )
                """);
        List<Object> params = new ArrayList<>();
        params.add(cityCode);
        params.add(viewerUserId);
        params.add(viewerUserId);
        if (hideMinors) {
            sql.append(" AND u.birthday IS NOT NULL AND u.birthday <= ?");
            params.add(Date.valueOf(appTimeService.businessToday().minusYears(18)));
        }
        if (tag != null && !tag.isBlank()) {
            sql.append(" AND ? = ANY(p.map_tags)");
            params.add(tag.trim());
        }
        sql.append(" ORDER BY COALESCE(p.map_bumped_at, p.map_updated_at, u.updated_at) DESC, u.id DESC LIMIT ? OFFSET ?");
        params.add(fetchLimit);
        params.add(offset);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        boolean hasMore = rows.size() > size;
        int take = Math.min(rows.size(), size);
        List<UserMapCard> items = new ArrayList<>(take);
        for (int i = 0; i < take; i++) {
            Map<String, Object> r = rows.get(i);
            items.add(new UserMapCard(
                    ((Number) r.get("user_id")).longValue(),
                    str(r.get("username"), ""),
                    str(r.get("nickname"), ""),
                    r.get("avatar_media_id") instanceof Number n ? n.longValue() : null,
                    str(r.get("city_code"), ""),
                    str(r.get("primary_fursona_name"), ""),
                    str(r.get("primary_fursona_species"), ""),
                    str(r.get("map_tagline"), ""),
                    toStringList(r.get("map_tags"))
            ));
        }
        return new UserCityMemberPage(cityCode, page, size, hasMore && page < maxPageDepth, items);
    }

    public MyMapSettingResponse getMyMapSetting(Long userId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT u.country_code, u.province_code, u.city_code, u.birthday,
                       COALESCE(p.show_on_user_map, FALSE) AS show_on_user_map,
                       COALESCE(p.map_tagline, '') AS map_tagline,
                       p.map_tags
                FROM users u
                LEFT JOIN user_privacy_settings p ON p.user_id = u.id
                WHERE u.id = ?
                """, userId);
        if (rows.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        Map<String, Object> r = rows.getFirst();
        boolean minor = isMinorByBirthday(toLocalDate(r.get("birthday")));
        return new MyMapSettingResponse(
                Boolean.TRUE.equals(r.get("show_on_user_map")),
                str(r.get("country_code"), "CN"),
                str(r.get("province_code"), ""),
                str(r.get("city_code"), ""),
                str(r.get("map_tagline"), ""),
                toStringList(r.get("map_tags")),
                minor,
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

        List<Map<String, Object>> userRows = jdbcTemplate.queryForList(
                "SELECT u.birthday, p.map_suspended_until FROM users u LEFT JOIN user_privacy_settings p ON p.user_id = u.id WHERE u.id = ?",
                userId);
        if (userRows.isEmpty()) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        Object suspendedRaw = userRows.getFirst().get("map_suspended_until");
        if (req.showOnUserMap() && suspendedRaw != null) {
            java.time.OffsetDateTime suspendedUntil = suspendedRaw instanceof java.sql.Timestamp ts
                    ? ts.toInstant().atOffset(java.time.ZoneOffset.UTC)
                    : (suspendedRaw instanceof java.time.OffsetDateTime odt ? odt : null);
            if (suspendedUntil != null && suspendedUntil.isAfter(java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC))) {
                throw new BusinessException(ErrorCode.FORBIDDEN,
                        "Map visibility is suspended until " + suspendedUntil);
            }
        }
        boolean minor = isMinorByBirthday(toLocalDate(userRows.getFirst().get("birthday")));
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
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT email_verified, created_at FROM users WHERE id = ? AND deleted_at IS NULL", viewerUserId);
        if (rows.isEmpty()) {
            return;
        }
        if (requireVerified && !Boolean.TRUE.equals(rows.getFirst().get("email_verified"))) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "Verify your email before browsing city member lists");
        }
        if (minAgeHours > 0 && rows.getFirst().get("created_at") instanceof java.sql.Timestamp ts) {
            java.time.OffsetDateTime createdAt = ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
            if (createdAt.plusHours(minAgeHours).isAfter(java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC))) {
                throw new BusinessException(ErrorCode.FORBIDDEN,
                        "Account must be at least " + minAgeHours + " hours old to browse city member lists");
            }
        }
    }

    private boolean isViewerMinor(Long viewerUserId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT birthday FROM users WHERE id = ?", viewerUserId);
        if (rows.isEmpty()) {
            return false;
        }
        return isMinorByBirthday(toLocalDate(rows.getFirst().get("birthday")));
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

    private boolean isMinorByBirthday(LocalDate birthday) {
        if (birthday == null) {
            return false;
        }
        return appTimeService.isMinor(birthday);
    }

    private static String normalizeCode(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }

    private static String str(Object o, String fallback) {
        return o == null ? fallback : String.valueOf(o);
    }

    private static LocalDate toLocalDate(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof LocalDate ld) {
            return ld;
        }
        if (o instanceof Date d) {
            return d.toLocalDate();
        }
        return LocalDate.parse(String.valueOf(o));
    }

    private static List<String> toStringList(Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (raw instanceof List<?> list) {
            List<String> out = new ArrayList<>(list.size());
            for (Object item : list) {
                if (item != null) {
                    out.add(String.valueOf(item));
                }
            }
            return out;
        }
        if (raw instanceof String[] arr) {
            return Arrays.asList(arr);
        }
        if (raw instanceof Array sqlArr) {
            try {
                Object value = sqlArr.getArray();
                if (value instanceof String[] arr) {
                    return Arrays.asList(arr);
                }
            } catch (Exception ignored) {
                return List.of();
            }
        }
        return List.of();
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
