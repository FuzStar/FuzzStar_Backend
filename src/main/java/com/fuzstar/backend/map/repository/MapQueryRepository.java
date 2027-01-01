package com.fuzstar.backend.map.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Typed read-side repository for city-level convention map, user map, and friend-finding plaza.
 * Keeps PostgreSQL dynamic join/array queries isolated from business services without raw {@code Map} rows.
 */
@Repository
public class MapQueryRepository {

    private final JdbcTemplate jdbcTemplate;

    public MapQueryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<ConventionRow> findConventions(String status, String countryCode, String provinceCode,
                                               boolean upcomingOnly, LocalDate businessToday) {
        StringBuilder sql = new StringBuilder("""
                SELECT c.id, c.slug, c.name, c.city, c.country_code, c.province_code, c.city_code,
                       c.start_date, c.end_date, c.status,
                       (SELECT COUNT(*) FROM convention_checkins cc WHERE cc.convention_id = c.id) AS checkin_count
                FROM conventions c
                WHERE c.map_visible = TRUE
                  AND c.status = ?
                """);
        List<Object> params = new ArrayList<>();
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
            sql.append(" AND c.end_date >= ?");
            params.add(Date.valueOf(businessToday));
        }
        sql.append(" ORDER BY c.start_date DESC LIMIT 500");

        return jdbcTemplate.query(sql.toString(), (rs, i) -> new ConventionRow(
                rs.getLong("id"),
                str(rs.getString("slug"), ""),
                str(rs.getString("name"), ""),
                str(rs.getString("city"), ""),
                str(rs.getString("country_code"), "CN"),
                str(rs.getString("province_code"), ""),
                str(rs.getString("city_code"), ""),
                toLocalDate(rs.getDate("start_date")),
                toLocalDate(rs.getDate("end_date")),
                str(rs.getString("status"), ""),
                rs.getLong("checkin_count")
        ), params.toArray());
    }

    public List<CityBubbleRow> findUserCityBubbles(String countryCode, String provinceCode) {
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
        return jdbcTemplate.query(sql.toString(), (rs, i) -> new CityBubbleRow(
                str(rs.getString("country_code"), "CN"),
                str(rs.getString("province_code"), ""),
                str(rs.getString("city_code"), ""),
                rs.getLong("member_count")
        ), params.toArray());
    }

    public List<CityMemberRow> findCityMembers(Long viewerUserId, String cityCode, String tag,
                                               boolean hideMinors, LocalDate adultCutoff,
                                               int limit, int offset) {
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
            params.add(Date.valueOf(adultCutoff));
        }
        if (tag != null && !tag.isBlank()) {
            sql.append(" AND ? = ANY(p.map_tags)");
            params.add(tag.trim());
        }
        sql.append(" ORDER BY COALESCE(p.map_bumped_at, p.map_updated_at, u.updated_at) DESC, u.id DESC LIMIT ? OFFSET ?");
        params.add(limit);
        params.add(offset);

        return jdbcTemplate.query(sql.toString(), (rs, i) -> new CityMemberRow(
                rs.getLong("user_id"),
                str(rs.getString("username"), ""),
                str(rs.getString("nickname"), ""),
                nullableLong(rs, "avatar_media_id"),
                str(rs.getString("city_code"), ""),
                str(rs.getString("primary_fursona_name"), ""),
                str(rs.getString("primary_fursona_species"), ""),
                str(rs.getString("map_tagline"), ""),
                readTextArray(rs, "map_tags")
        ), params.toArray());
    }

    public Optional<MyMapSettingRow> findMyMapSetting(Long userId) {
        List<MyMapSettingRow> rows = jdbcTemplate.query("""
                SELECT u.country_code, u.province_code, u.city_code, u.birthday,
                       COALESCE(p.show_on_user_map, FALSE) AS show_on_user_map,
                       COALESCE(p.map_tagline, '') AS map_tagline,
                       p.map_tags
                FROM users u
                LEFT JOIN user_privacy_settings p ON p.user_id = u.id
                WHERE u.id = ?
                """, (rs, i) -> new MyMapSettingRow(
                str(rs.getString("country_code"), "CN"),
                str(rs.getString("province_code"), ""),
                str(rs.getString("city_code"), ""),
                toLocalDate(rs.getDate("birthday")),
                rs.getBoolean("show_on_user_map"),
                str(rs.getString("map_tagline"), ""),
                readTextArray(rs, "map_tags")
        ), userId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    public Optional<UserSuspensionRow> findUserBirthdayAndSuspension(Long userId) {
        List<UserSuspensionRow> rows = jdbcTemplate.query(
                "SELECT u.birthday, p.map_suspended_until FROM users u LEFT JOIN user_privacy_settings p ON p.user_id = u.id WHERE u.id = ?",
                (rs, i) -> new UserSuspensionRow(
                        toLocalDate(rs.getDate("birthday")),
                        toOffsetDateTime(rs.getTimestamp("map_suspended_until"))
                ), userId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    public Optional<ViewerEligibilityRow> findViewerEligibility(Long viewerUserId) {
        List<ViewerEligibilityRow> rows = jdbcTemplate.query(
                "SELECT email_verified, created_at FROM users WHERE id = ? AND deleted_at IS NULL",
                (rs, i) -> new ViewerEligibilityRow(
                        rs.getBoolean("email_verified"),
                        toOffsetDateTime(rs.getTimestamp("created_at"))
                ), viewerUserId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    public Optional<LocalDate> findUserBirthday(Long userId) {
        List<LocalDate> rows = jdbcTemplate.query(
                "SELECT birthday FROM users WHERE id = ?",
                (rs, i) -> toLocalDate(rs.getDate("birthday")),
                userId);
        return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.getFirst());
    }

    public List<PlazaCandidateRow> findPlazaCandidates(Long viewerUserId, String countryCode, String provinceCode,
                                                       String cityCode, String tag, String species,
                                                       boolean excludeFollowing, boolean hideMinors,
                                                       LocalDate adultCutoff, int limit, int offset) {
        StringBuilder sql = new StringBuilder("""
                SELECT u.id AS user_id, u.username, u.nickname, u.avatar_media_id,
                       u.country_code, u.province_code, u.city_code, u.interest_tags, u.birthday,
                       f.name AS primary_fursona_name, f.species AS primary_fursona_species,
                       p.map_tagline, p.map_tags, COALESCE(p.map_bumped_at, p.map_updated_at, u.updated_at) AS bumped_at
                FROM users u
                INNER JOIN user_privacy_settings p ON p.user_id = u.id
                LEFT JOIN fursonas f ON f.id = u.primary_fursona_id AND f.deleted_at IS NULL AND f.visibility = 'PUBLIC'
                WHERE p.show_on_user_map = TRUE
                  AND (p.map_suspended_until IS NULL OR p.map_suspended_until <= NOW())
                  AND p.profile_visibility = 'PUBLIC'
                  AND u.status = 'ACTIVE'
                  AND u.deleted_at IS NULL
                  AND u.id <> ?
                  AND NOT EXISTS (
                      SELECT 1 FROM user_blocks b
                      WHERE (b.blocker_id = ? AND b.blocked_id = u.id)
                         OR (b.blocker_id = u.id AND b.blocked_id = ?)
                  )
                """);
        List<Object> params = new ArrayList<>();
        params.add(viewerUserId);
        params.add(viewerUserId);
        params.add(viewerUserId);
        if (excludeFollowing) {
            sql.append("""
                    AND NOT EXISTS (
                        SELECT 1 FROM user_follows uf
                        WHERE uf.follower_id = ? AND uf.followee_id = u.id
                    )
                    """);
            params.add(viewerUserId);
        }
        if (hideMinors) {
            sql.append(" AND u.birthday IS NOT NULL AND u.birthday <= ?");
            params.add(Date.valueOf(adultCutoff));
        }
        if (countryCode != null && !countryCode.isBlank()) {
            sql.append(" AND u.country_code = ?");
            params.add(countryCode.trim().toUpperCase(Locale.ROOT));
        }
        if (provinceCode != null && !provinceCode.isBlank()) {
            sql.append(" AND u.province_code = ?");
            params.add(provinceCode.trim().toUpperCase(Locale.ROOT));
        }
        if (cityCode != null && !cityCode.isBlank()) {
            sql.append(" AND u.city_code = ?");
            params.add(cityCode.trim().toUpperCase(Locale.ROOT));
        }
        if (tag != null && !tag.isBlank()) {
            sql.append(" AND ? = ANY(p.map_tags)");
            params.add(tag.trim());
        }
        if (species != null && !species.isBlank()) {
            sql.append(" AND LOWER(f.species) = LOWER(?)");
            params.add(species.trim());
        }
        sql.append(" ORDER BY COALESCE(p.map_bumped_at, p.map_updated_at, u.updated_at) DESC, u.id DESC LIMIT ? OFFSET ?");
        params.add(limit);
        params.add(offset);

        return jdbcTemplate.query(sql.toString(), (rs, i) -> new PlazaCandidateRow(
                rs.getLong("user_id"),
                str(rs.getString("username"), ""),
                str(rs.getString("nickname"), ""),
                nullableLong(rs, "avatar_media_id"),
                str(rs.getString("country_code"), "CN"),
                str(rs.getString("province_code"), ""),
                str(rs.getString("city_code"), ""),
                str(rs.getString("primary_fursona_name"), ""),
                str(rs.getString("primary_fursona_species"), ""),
                str(rs.getString("map_tagline"), ""),
                readTextArray(rs, "map_tags"),
                readTextArray(rs, "interest_tags"),
                toOffsetDateTime(rs.getTimestamp("bumped_at"))
        ), params.toArray());
    }

    public Optional<BumpStateRow> findBumpState(Long userId) {
        List<BumpStateRow> rows = jdbcTemplate.query("""
                SELECT show_on_user_map, map_bumped_at, map_suspended_until
                FROM user_privacy_settings WHERE user_id = ?
                """, (rs, i) -> new BumpStateRow(
                rs.getBoolean("show_on_user_map"),
                toOffsetDateTime(rs.getTimestamp("map_bumped_at")),
                toOffsetDateTime(rs.getTimestamp("map_suspended_until"))
        ), userId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    public Optional<PlazaViewerRow> findPlazaViewer(Long viewerUserId) {
        List<PlazaViewerRow> rows = jdbcTemplate.query("""
                SELECT u.email_verified, u.created_at, u.birthday, u.province_code, u.city_code, u.interest_tags,
                       f.species AS primary_species, p.map_tags
                FROM users u
                LEFT JOIN fursonas f ON f.id = u.primary_fursona_id AND f.deleted_at IS NULL
                LEFT JOIN user_privacy_settings p ON p.user_id = u.id
                WHERE u.id = ? AND u.deleted_at IS NULL
                """, (rs, i) -> new PlazaViewerRow(
                rs.getBoolean("email_verified"),
                toOffsetDateTime(rs.getTimestamp("created_at")),
                toLocalDate(rs.getDate("birthday")),
                str(rs.getString("province_code"), ""),
                str(rs.getString("city_code"), ""),
                readTextArray(rs, "interest_tags"),
                str(rs.getString("primary_species"), ""),
                readTextArray(rs, "map_tags")
        ), viewerUserId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    public Set<Long> findSharedConventionUserIds(Long viewerUserId) {
        List<Long> ids = jdbcTemplate.query("""
                SELECT DISTINCT other.user_id
                FROM convention_checkins mine
                INNER JOIN convention_checkins other
                    ON other.convention_id = mine.convention_id AND other.user_id <> mine.user_id
                WHERE mine.user_id = ?
                LIMIT 500
                """, (rs, i) -> rs.getLong("user_id"), viewerUserId);
        return new HashSet<>(ids);
    }

    private static String str(String s, String fallback) {
        return s == null ? fallback : s;
    }

    private static Long nullableLong(ResultSet rs, String col) throws SQLException {
        long val = rs.getLong(col);
        return rs.wasNull() ? null : val;
    }

    private static LocalDate toLocalDate(Date d) {
        return d == null ? null : d.toLocalDate();
    }

    private static OffsetDateTime toOffsetDateTime(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atOffset(ZoneOffset.UTC);
    }

    private static List<String> readTextArray(ResultSet rs, String col) throws SQLException {
        Array arr = rs.getArray(col);
        if (arr == null) {
            return List.of();
        }
        try {
            Object raw = arr.getArray();
            if (raw instanceof String[] strings) {
                return Arrays.asList(strings);
            }
            return List.of();
        } finally {
            arr.free();
        }
    }

    public record ConventionRow(long id, String slug, String name, String city, String countryCode,
                                String provinceCode, String cityCode, LocalDate startDate, LocalDate endDate,
                                String status, long checkinCount) {}

    public record CityBubbleRow(String countryCode, String provinceCode, String cityCode, long memberCount) {}

    public record CityMemberRow(long userId, String username, String nickname, Long avatarMediaId,
                                String cityCode, String primaryFursonaName, String primaryFursonaSpecies,
                                String mapTagline, List<String> mapTags) {}

    public record MyMapSettingRow(String countryCode, String provinceCode, String cityCode, LocalDate birthday,
                                  boolean showOnUserMap, String mapTagline, List<String> mapTags) {}

    public record UserSuspensionRow(LocalDate birthday, OffsetDateTime suspendedUntil) {}

    public record ViewerEligibilityRow(boolean emailVerified, OffsetDateTime createdAt) {}

    public record PlazaCandidateRow(long userId, String username, String nickname, Long avatarMediaId,
                                    String countryCode, String provinceCode, String cityCode,
                                    String primaryFursonaName, String primaryFursonaSpecies,
                                    String mapTagline, List<String> mapTags, List<String> interestTags,
                                    OffsetDateTime bumpedAt) {}

    public record BumpStateRow(boolean showOnUserMap, OffsetDateTime lastBump, OffsetDateTime suspendedUntil) {}

    public record PlazaViewerRow(boolean emailVerified, OffsetDateTime createdAt, LocalDate birthday,
                                 String provinceCode, String cityCode, List<String> interestTags,
                                 String primarySpecies, List<String> mapTags) {}
}
