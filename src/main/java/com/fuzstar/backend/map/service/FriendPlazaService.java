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
import com.fuzstar.backend.map.repository.MapQueryRepository;
import com.fuzstar.backend.map.repository.MapQueryRepository.BumpStateRow;
import com.fuzstar.backend.map.repository.MapQueryRepository.PlazaCandidateRow;
import com.fuzstar.backend.map.repository.MapQueryRepository.PlazaViewerRow;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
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
    private final MapQueryRepository mapQueryRepository;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;
    private final AppTimeService appTimeService;

    public FriendPlazaService(JdbcTemplate jdbcTemplate,
                              MapQueryRepository mapQueryRepository,
                              DynamicConfigService configService,
                              AuditLogService auditLogService,
                              AppTimeService appTimeService) {
        this.jdbcTemplate = jdbcTemplate;
        this.mapQueryRepository = mapQueryRepository;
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
        LocalDate adultCutoff = appTimeService.businessToday().minusYears(18);
        int offset = (page - 1) * size;

        List<PlazaCandidateRow> rows = mapQueryRepository.findPlazaCandidates(
                viewerUserId, countryCode, provinceCode, cityCode, tag, species,
                false, hideMinors, adultCutoff, size + 1, offset);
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
        BumpStateRow state = mapQueryRepository.findBumpState(userId)
                .filter(BumpStateRow::showOnUserMap)
                .orElseThrow(() -> new BusinessException(ErrorCode.VALIDATION_FAILED, "Enable your map card before bumping"));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (state.suspendedUntil() != null && state.suspendedUntil().isAfter(now)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Your map card is currently suspended");
        }
        int cooldownHours = Math.max(1, configService.getInt("map.user.bump_cooldown_hours", 24));
        if (state.lastBump() != null) {
            OffsetDateTime nextAllowed = state.lastBump().plusHours(cooldownHours);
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
        LocalDate adultCutoff = appTimeService.businessToday().minusYears(18);

        List<PlazaCandidateRow> candidates = mapQueryRepository.findPlazaCandidates(
                viewer.userId(), countryCode, provinceCode, cityCode, tag, species,
                excludeFollowing, hideMinors, adultCutoff, poolLimit, 0);
        Set<Long> sharedConventionUsers = mapQueryRepository.findSharedConventionUserIds(viewer.userId());
        MatchWeights weights = loadWeights();

        List<FriendCard> scored = new ArrayList<>(candidates.size());
        for (PlazaCandidateRow r : candidates) {
            ScoredMatch sm = scoreCandidate(
                    viewer, r.countryCode(), r.provinceCode(), r.cityCode(),
                    r.mapTags(), r.interestTags(), r.primaryFursonaSpecies(),
                    sharedConventionUsers.contains(r.userId()), r.bumpedAt(), weights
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
        PlazaViewerRow r = mapQueryRepository.findPlazaViewer(viewerUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED, "Viewer account not found"));
        if (configService.getBoolean("map.user.require_email_verified", true) && !r.emailVerified()) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "Verify your email before browsing the friend plaza/matches");
        }
        int minAgeHours = Math.max(0, configService.getInt("map.user.min_account_age_hours", 0));
        if (minAgeHours > 0 && r.createdAt() != null
                && r.createdAt().plusHours(minAgeHours).isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "Account must be at least " + minAgeHours + " hours old to browse friend lists");
        }
        return new ViewerProfile(
                viewerUserId, r.provinceCode(), r.cityCode(), r.primarySpecies(),
                lowerSet(r.mapTags()), lowerSet(r.interestTags()), appTimeService.isMinor(r.birthday())
        );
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

    private static FriendCard toCard(PlazaCandidateRow r, int score, List<String> reasons) {
        return new FriendCard(
                r.userId(), r.username(), r.nickname(), r.avatarMediaId(),
                r.countryCode(), r.provinceCode(), r.cityCode(),
                r.primaryFursonaName(), r.primaryFursonaSpecies(),
                r.mapTagline(), r.mapTags(), r.interestTags(),
                r.bumpedAt(), score, reasons
        );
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
