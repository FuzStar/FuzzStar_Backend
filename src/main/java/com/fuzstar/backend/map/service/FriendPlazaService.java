package com.fuzstar.backend.map.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.time.AppTimeService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.AdminMapTakedownResponse;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.BumpCardResponse;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.FriendCard;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.FriendMatchResponse;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.FriendPlazaPage;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * V41 Friend-Finding Plaza, Explainable Matching Algorithm, Bump Cooldown & Admin Takedown.
 */
@Service
public class FriendPlazaService {

    private final JdbcTemplate jdbcTemplate;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;
    private final AppTimeService appTimeService;

    public FriendPlazaService(JdbcTemplate jdbcTemplate,
                              DynamicConfigService configService,
                              AuditLogService auditLogService,
                              AppTimeService appTimeService) {
        this.jdbcTemplate = jdbcTemplate;
        this.configService = configService;
        this.auditLogService = auditLogService;
        this.appTimeService = appTimeService;
    }

    public FriendPlazaPage listPlaza(Long viewerUserId, String countryCode, String provinceCode,
                                     String cityCode, String tag, String species, String sort,
                                     int requestedPage, int requestedSize) {
        if (!configService.getBoolean("feature.friend_plaza.enabled", true)) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Friend plaza is disabled");
        }
        ViewerProfile viewer = assertViewerEligible(viewerUserId);

        int maxPageSize = Math.max(1, Math.min(50, configService.getInt("map.user.max_page_size", 20)));
        int maxPageDepth = Math.max(1, Math.min(20, configService.getInt("map.user.max_page_depth", 10)));
        int page = Math.max(1, requestedPage);
        int size = Math.max(1, Math.min(maxPageSize, requestedSize));
        if (page > maxPageDepth) {
            throw new BusinessException(ErrorCode.RATE_LIMITED,
                    "Page depth exceeds anti-scraping limit (" + maxPageDepth + ")");
        }
        String normSort = (sort == null || sort.isBlank()) ? "LATEST" : sort.trim().toUpperCase(Locale.ROOT);
        if (!List.of("LATEST", "MATCH").contains(normSort)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "sort must be LATEST or MATCH");
        }
        if ("MATCH".equals(normSort)) {
            List<FriendCard> ranked = computeMatches(viewer, countryCode, provinceCode, cityCode, tag, species, false,
                    maxPageSize * maxPageDepth);
            int from = Math.min(ranked.size(), (page - 1) * size);
            int to = Math.min(ranked.size(), from + size);
            boolean hasMore = to < ranked.size() && page < maxPageDepth;
            return new FriendPlazaPage(page, size, hasMore, normSort, ranked.subList(from, to));
        }

        boolean hideMinors = !viewer.minor() && configService.getBoolean("map.user.hide_minors_from_adults", false);
        int offset = (page - 1) * size;
        int fetchLimit = size + 1;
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
        if (hideMinors) {
            sql.append(" AND u.birthday IS NOT NULL AND u.birthday <= ?");
            params.add(java.sql.Date.valueOf(appTimeService.businessToday().minusYears(18)));
        }
        appendFilters(sql, params, countryCode, provinceCode, cityCode, tag, species);
        sql.append(" ORDER BY COALESCE(p.map_bumped_at, p.map_updated_at, u.updated_at) DESC, u.id DESC LIMIT ? OFFSET ?");
        params.add(fetchLimit);
        params.add(offset);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        boolean hasMore = rows.size() > size;
        int take = Math.min(rows.size(), size);
        List<FriendCard> items = new ArrayList<>(take);
        for (int i = 0; i < take; i++) {
            items.add(toCard(rows.get(i), 0, List.of()));
        }
        return new FriendPlazaPage(page, size, hasMore && page < maxPageDepth, normSort, items);
    }

    public FriendMatchResponse getMatches(Long viewerUserId, String cityCode, String tag,
                                          boolean excludeFollowing, int requestedLimit) {
        if (!configService.getBoolean("feature.friend_match.enabled", true)) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Friend matching is disabled");
        }
        ViewerProfile viewer = assertViewerEligible(viewerUserId);
        int maxPageSize = Math.max(1, Math.min(50, configService.getInt("map.user.max_page_size", 20)));
        int limit = Math.max(1, Math.min(maxPageSize, requestedLimit));
        List<FriendCard> ranked = computeMatches(viewer, null, null, cityCode, tag, null, excludeFollowing, limit);
        return new FriendMatchResponse(ranked.size(), ranked);
    }

    @Transactional
    public BumpCardResponse bumpMyCard(Long userId) {
        if (!configService.getBoolean("feature.friend_plaza.enabled", true)
                && !configService.getBoolean("feature.user_map.enabled", true)) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Friend map/plaza is disabled");
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT show_on_user_map, map_bumped_at, map_suspended_until
                FROM user_privacy_settings WHERE user_id = ?
                """, userId);
        if (rows.isEmpty() || !Boolean.TRUE.equals(rows.getFirst().get("show_on_user_map"))) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Enable your map card before bumping");
        }
        Map<String, Object> r = rows.getFirst();
        OffsetDateTime suspendedUntil = toOffsetDateTime(r.get("map_suspended_until"));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (suspendedUntil != null && suspendedUntil.isAfter(now)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Your map card is currently suspended");
        }
        int cooldownHours = Math.max(1, configService.getInt("map.user.bump_cooldown_hours", 24));
        OffsetDateTime lastBump = toOffsetDateTime(r.get("map_bumped_at"));
        if (lastBump != null) {
            OffsetDateTime nextAllowed = lastBump.plusHours(cooldownHours);
            if (nextAllowed.isAfter(now)) {
                throw new BusinessException(ErrorCode.RATE_LIMITED,
                        "Card bump is in cooldown until " + nextAllowed);
            }
        }
        jdbcTemplate.update(
                "UPDATE user_privacy_settings SET map_bumped_at = NOW(), updated_at = NOW() WHERE user_id = ?",
                userId);
        return new BumpCardResponse(true, now, now.plusHours(cooldownHours));
    }

    @Transactional
    public AdminMapTakedownResponse adminTakedownUser(Long actorId, Long targetUserId, String reason, int suspendDays) {
        String cleanReason = reason == null ? "" : reason.trim();
        OffsetDateTime suspendedUntil = suspendDays > 0
                ? OffsetDateTime.now(ZoneOffset.UTC).plusDays(suspendDays)
                : null;
        jdbcTemplate.update("""
                INSERT INTO user_privacy_settings
                    (user_id, show_on_user_map, map_tagline, map_tags, map_suspended_until, map_suspend_reason, map_updated_at, updated_at)
                VALUES (?, FALSE, '', '{}'::text[], ?, ?, NOW(), NOW())
                ON CONFLICT (user_id) DO UPDATE SET
                    show_on_user_map = FALSE,
                    map_tagline = '',
                    map_tags = '{}'::text[],
                    map_suspended_until = EXCLUDED.map_suspended_until,
                    map_suspend_reason = EXCLUDED.map_suspend_reason,
                    map_updated_at = NOW(),
                    updated_at = NOW()
                """, targetUserId, suspendedUntil == null ? null : Timestamp.from(suspendedUntil.toInstant()), cleanReason);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("targetUserId", targetUserId);
        detail.put("suspendDays", suspendDays);
        detail.put("reason", cleanReason);
        auditLogService.record(actorId, "MAP_CARD_TAKEDOWN", "USER", targetUserId, detail);
        return new AdminMapTakedownResponse(targetUserId, false, suspendedUntil, cleanReason);
    }

    /**
     * Pure deterministic, explainable scoring helper (exposed package-private for unit testing).
     */
    ScoredMatch scoreCandidate(ViewerProfile viewer, String candCountry, String candProvince, String candCity,
                               List<String> candMapTags, List<String> candInterestTags, String candSpecies,
                               boolean sharesConvention, OffsetDateTime candBumpedAt, MatchWeights weights) {
        int score = 0;
        List<String> reasons = new ArrayList<>();

        if (!viewer.cityCode().isEmpty() && viewer.cityCode().equalsIgnoreCase(candCity)) {
            score += weights.sameCity();
            reasons.add("同城");
        } else if (!viewer.provinceCode().isEmpty() && viewer.provinceCode().equalsIgnoreCase(candProvince)) {
            score += weights.sameProvince();
            reasons.add("同省");
        }

        int sharedMapTagCount = 0;
        for (String t : candMapTags) {
            if (viewer.mapTags().contains(t.toLowerCase(Locale.ROOT))) {
                sharedMapTagCount++;
                if (sharedMapTagCount <= 3) {
                    score += weights.sharedMapTag();
                    reasons.add("共同扩列标签: " + t);
                }
            }
        }

        int sharedInterestCount = 0;
        for (String t : candInterestTags) {
            if (viewer.interestTags().contains(t.toLowerCase(Locale.ROOT))) {
                sharedInterestCount++;
                if (sharedInterestCount <= 3) {
                    score += weights.sharedInterestTag();
                    reasons.add("共同兴趣: " + t);
                }
            }
        }

        if (!viewer.primarySpecies().isEmpty() && viewer.primarySpecies().equalsIgnoreCase(candSpecies)) {
            score += weights.sameSpecies();
            reasons.add("同物种: " + candSpecies);
        }

        if (sharesConvention) {
            score += weights.commonConvention();
            reasons.add("共同参加过展会");
        }

        if (candBumpedAt != null && Duration.between(candBumpedAt, OffsetDateTime.now(ZoneOffset.UTC)).toDays() <= 7) {
            score += weights.recentActive();
            reasons.add("近期活跃");
        }

        return new ScoredMatch(score, reasons);
    }

    private List<FriendCard> computeMatches(ViewerProfile viewer, String countryCode, String provinceCode,
                                            String cityCode, String tag, String species,
                                            boolean excludeFollowing, int limit) {
        boolean hideMinors = !viewer.minor() && configService.getBoolean("map.user.hide_minors_from_adults", false);
        int poolLimit = Math.max(20, Math.min(500, configService.getInt("map.match.candidate_pool_limit", 200)));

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
        params.add(viewer.userId());
        params.add(viewer.userId());
        params.add(viewer.userId());
        if (excludeFollowing) {
            sql.append("""
                    AND NOT EXISTS (
                        SELECT 1 FROM user_follows uf
                        WHERE uf.follower_id = ? AND uf.followee_id = u.id
                    )
                    """);
            params.add(viewer.userId());
        }
        if (hideMinors) {
            sql.append(" AND u.birthday IS NOT NULL AND u.birthday <= ?");
            params.add(java.sql.Date.valueOf(appTimeService.businessToday().minusYears(18)));
        }
        appendFilters(sql, params, countryCode, provinceCode, cityCode, tag, species);
        sql.append(" ORDER BY COALESCE(p.map_bumped_at, p.map_updated_at, u.updated_at) DESC LIMIT ?");
        params.add(poolLimit);

        List<Map<String, Object>> candidates = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        Set<Long> sharedConventionUsers = loadSharedConventionUsers(viewer.userId());
        MatchWeights weights = loadWeights();

        List<FriendCard> scored = new ArrayList<>(candidates.size());
        for (Map<String, Object> r : candidates) {
            Long candId = ((Number) r.get("user_id")).longValue();
            List<String> mapTags = toStringList(r.get("map_tags"));
            List<String> interestTags = toStringList(r.get("interest_tags"));
            String candSpecies = str(r.get("primary_fursona_species"), "");
            OffsetDateTime bumpedAt = toOffsetDateTime(r.get("bumped_at"));
            ScoredMatch sm = scoreCandidate(
                    viewer,
                    str(r.get("country_code"), "CN"),
                    str(r.get("province_code"), ""),
                    str(r.get("city_code"), ""),
                    mapTags,
                    interestTags,
                    candSpecies,
                    sharedConventionUsers.contains(candId),
                    bumpedAt,
                    weights
            );
            scored.add(toCard(r, sm.score(), sm.reasons()));
        }
        scored.sort(Comparator.comparingInt(FriendCard::matchScore).reversed()
                .thenComparing(FriendCard::bumpedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return scored.size() > limit ? new ArrayList<>(scored.subList(0, limit)) : scored;
    }

    private ViewerProfile assertViewerEligible(Long viewerUserId) {
        if (viewerUserId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Authentication required");
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT u.email_verified, u.created_at, u.birthday, u.province_code, u.city_code, u.interest_tags,
                       f.species AS primary_species, p.map_tags
                FROM users u
                LEFT JOIN fursonas f ON f.id = u.primary_fursona_id AND f.deleted_at IS NULL
                LEFT JOIN user_privacy_settings p ON p.user_id = u.id
                WHERE u.id = ? AND u.deleted_at IS NULL
                """, viewerUserId);
        if (rows.isEmpty()) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Viewer account not found");
        }
        Map<String, Object> r = rows.getFirst();
        if (configService.getBoolean("map.user.require_email_verified", true)
                && !Boolean.TRUE.equals(r.get("email_verified"))) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "Verify your email before browsing the friend plaza/matches");
        }
        int minAgeHours = Math.max(0, configService.getInt("map.user.min_account_age_hours", 0));
        if (minAgeHours > 0) {
            OffsetDateTime createdAt = toOffsetDateTime(r.get("created_at"));
            if (createdAt != null && createdAt.plusHours(minAgeHours).isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
                throw new BusinessException(ErrorCode.FORBIDDEN,
                        "Account must be at least " + minAgeHours + " hours old to browse friend lists");
            }
        }
        Set<String> myMapTags = lowerSet(toStringList(r.get("map_tags")));
        Set<String> myInterestTags = lowerSet(toStringList(r.get("interest_tags")));
        boolean minor = isMinorByBirthday(toLocalDate(r.get("birthday")));
        return new ViewerProfile(
                viewerUserId,
                str(r.get("province_code"), ""),
                str(r.get("city_code"), ""),
                str(r.get("primary_species"), ""),
                myMapTags,
                myInterestTags,
                minor
        );
    }

    private Set<Long> loadSharedConventionUsers(Long viewerUserId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT DISTINCT other.user_id
                FROM convention_checkins mine
                INNER JOIN convention_checkins other
                    ON other.convention_id = mine.convention_id AND other.user_id <> mine.user_id
                WHERE mine.user_id = ?
                LIMIT 500
                """, viewerUserId);
        Set<Long> ids = new HashSet<>(rows.size());
        for (Map<String, Object> r : rows) {
            Object uid = r.get("user_id");
            if (uid instanceof Number n) {
                ids.add(n.longValue());
            }
        }
        return ids;
    }

    private MatchWeights loadWeights() {
        return new MatchWeights(
                configService.getInt("map.match.weight.same_city", 40),
                configService.getInt("map.match.weight.same_province", 20),
                configService.getInt("map.match.weight.shared_map_tag", 12),
                configService.getInt("map.match.weight.shared_interest_tag", 8),
                configService.getInt("map.match.weight.same_species", 15),
                configService.getInt("map.match.weight.common_convention", 20),
                configService.getInt("map.match.weight.recent_active", 5)
        );
    }

    private static void appendFilters(StringBuilder sql, List<Object> params,
                                      String countryCode, String provinceCode, String cityCode,
                                      String tag, String species) {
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
    }

    private static FriendCard toCard(Map<String, Object> r, int score, List<String> reasons) {
        return new FriendCard(
                ((Number) r.get("user_id")).longValue(),
                str(r.get("username"), ""),
                str(r.get("nickname"), ""),
                r.get("avatar_media_id") instanceof Number n ? n.longValue() : null,
                str(r.get("country_code"), "CN"),
                str(r.get("province_code"), ""),
                str(r.get("city_code"), ""),
                str(r.get("primary_fursona_name"), ""),
                str(r.get("primary_fursona_species"), ""),
                str(r.get("map_tagline"), ""),
                toStringList(r.get("map_tags")),
                toStringList(r.get("interest_tags")),
                toOffsetDateTime(r.get("bumped_at")),
                score,
                reasons
        );
    }

    private boolean isMinorByBirthday(LocalDate birthday) {
        return appTimeService.isMinor(birthday);
    }

    private static Set<String> lowerSet(List<String> list) {
        Set<String> set = new HashSet<>(list.size());
        for (String s : list) {
            if (s != null && !s.isBlank()) {
                set.add(s.trim().toLowerCase(Locale.ROOT));
            }
        }
        return set;
    }

    private static String str(Object o, String fallback) {
        return o == null ? fallback : String.valueOf(o);
    }

    private static LocalDate toLocalDate(Object o) {
        if (o == null) return null;
        if (o instanceof LocalDate ld) return ld;
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        return LocalDate.parse(String.valueOf(o));
    }

    private static OffsetDateTime toOffsetDateTime(Object o) {
        if (o == null) return null;
        if (o instanceof OffsetDateTime odt) return odt;
        if (o instanceof Timestamp ts) return ts.toInstant().atOffset(ZoneOffset.UTC);
        return null;
    }

    private static List<String> toStringList(Object raw) {
        if (raw == null) return List.of();
        if (raw instanceof List<?> list) {
            List<String> out = new ArrayList<>(list.size());
            for (Object item : list) {
                if (item != null) out.add(String.valueOf(item));
            }
            return out;
        }
        if (raw instanceof String[] arr) return Arrays.asList(arr);
        if (raw instanceof Array sqlArr) {
            try {
                if (sqlArr.getArray() instanceof String[] arr) return Arrays.asList(arr);
            } catch (Exception ignored) {
                return List.of();
            }
        }
        return List.of();
    }

    record ViewerProfile(
            Long userId,
            String provinceCode,
            String cityCode,
            String primarySpecies,
            Set<String> mapTags,
            Set<String> interestTags,
            boolean minor
    ) {}

    record MatchWeights(
            int sameCity,
            int sameProvince,
            int sharedMapTag,
            int sharedInterestTag,
            int sameSpecies,
            int commonConvention,
            int recentActive
    ) {}

    record ScoredMatch(int score, List<String> reasons) {}
}
