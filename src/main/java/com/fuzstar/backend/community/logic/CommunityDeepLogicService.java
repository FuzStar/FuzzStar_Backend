package com.fuzstar.backend.community.logic;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pillars 1 & 2:
 * - Content Warnings (CW collapsible masks)
 * - Ordered Content Series / Collections
 * - User Relationship Tiers (FOLLOW / CLOSE_FRIEND / SPECIAL_CARE)
 */
@Service
public class CommunityDeepLogicService {

    private static final Set<String> VALID_CW_TAGS = Set.of("BLOOD_MILD", "HORROR", "SPOILER", "FLASHING", "SENSITIVE_STORY");
    private static final Set<String> VALID_TIERS = Set.of("FOLLOW", "CLOSE_FRIEND", "SPECIAL_CARE");
    private static final Set<String> VALID_SERIES_STATUS = Set.of("ONGOING", "COMPLETED", "PAUSED");

    private final JdbcTemplate jdbcTemplate;
    private final DynamicConfigService configService;

    public CommunityDeepLogicService(JdbcTemplate jdbcTemplate, DynamicConfigService configService) {
        this.jdbcTemplate = jdbcTemplate;
        this.configService = configService;
    }

    @Transactional
    public Map<String, Object> upsertContentWarning(Long userId, String targetType, Long targetId,
                                                    List<String> tags, String summaryNote) {
        if (!configService.getBoolean("feature.cw_mask.enabled", true)) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Content warning masks are disabled");
        }
        List<String> normalized = (tags == null ? List.<String>of() : tags).stream()
                .filter(t -> t != null && !t.isBlank())
                .map(t -> t.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
        for (String t : normalized) {
            if (!VALID_CW_TAGS.contains(t)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported CW tag: " + t);
            }
        }
        String normType = targetType.trim().toUpperCase(Locale.ROOT);
        String note = summaryNote == null ? "" : summaryNote.trim();
        long id = System.nanoTime();
        String pgArray = "{" + String.join(",", normalized) + "}";
        jdbcTemplate.update("""
                INSERT INTO content_warnings (id, target_type, target_id, cw_tags, summary_note, created_by, created_at, updated_at)
                VALUES (?, ?, ?, ?::text[], ?, ?, NOW(), NOW())
                ON CONFLICT (target_type, target_id)
                DO UPDATE SET cw_tags = EXCLUDED.cw_tags, summary_note = EXCLUDED.summary_note, updated_at = NOW()
                """, id, normType, targetId, pgArray, note, userId);
        return Map.of("targetType", normType, "targetId", targetId, "cwTags", normalized, "summaryNote", note);
    }

    public Map<String, Object> getContentWarning(String targetType, Long targetId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT target_type, target_id, cw_tags::text AS cw_tags, summary_note, updated_at FROM content_warnings WHERE target_type = ? AND target_id = ?",
                targetType.trim().toUpperCase(Locale.ROOT), targetId);
        return rows.isEmpty() ? Map.of() : rows.get(0);
    }

    @Transactional
    public Map<String, Object> createSeries(Long ownerId, String title, String description, String visibility, String status) {
        if (!configService.getBoolean("feature.content_series.enabled", true)) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Content series feature is disabled");
        }
        String normStatus = (status == null || status.isBlank()) ? "ONGOING" : status.trim().toUpperCase(Locale.ROOT);
        if (!VALID_SERIES_STATUS.contains(normStatus)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid series status: " + normStatus);
        }
        long id = com.baomidou.mybatisplus.core.toolkit.IdWorker.getId();
        String vis = (visibility == null || visibility.isBlank()) ? "PUBLIC" : visibility.trim().toUpperCase(Locale.ROOT);
        jdbcTemplate.update("""
                INSERT INTO content_series (id, owner_user_id, title, description, visibility, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, NOW(), NOW())
                """, id, ownerId, title.trim(), description == null ? "" : description.trim(), vis, normStatus);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("ownerUserId", ownerId);
        out.put("title", title.trim());
        out.put("visibility", vis);
        out.put("status", normStatus);
        return out;
    }

    @Transactional
    public Map<String, Object> addSeriesItem(Long actorId, Long seriesId, String itemType, Long itemId,
                                             String chapterLabel, int sortOrder) {
        Long ownerId = jdbcTemplate.queryForObject(
                "SELECT owner_user_id FROM content_series WHERE id = ?", Long.class, seriesId);
        if (ownerId == null || !ownerId.equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only series owner can add items");
        }
        long id = com.baomidou.mybatisplus.core.toolkit.IdWorker.getId();
        String normType = (itemType == null || itemType.isBlank()) ? "ARTWORK" : itemType.trim().toUpperCase(Locale.ROOT);
        jdbcTemplate.update("""
                INSERT INTO content_series_items (id, series_id, item_type, item_id, chapter_label, sort_order, created_at)
                VALUES (?, ?, ?, ?, ?, ?, NOW())
                ON CONFLICT (series_id, item_type, item_id)
                DO UPDATE SET chapter_label = EXCLUDED.chapter_label, sort_order = EXCLUDED.sort_order
                """, id, seriesId, normType, itemId, chapterLabel == null ? "" : chapterLabel.trim(), sortOrder);
        return Map.of("seriesId", seriesId, "itemType", normType, "itemId", itemId, "sortOrder", sortOrder);
    }

    public List<Map<String, Object>> listSeriesItems(Long seriesId) {
        return jdbcTemplate.queryForList("""
                SELECT item_type, item_id, chapter_label, sort_order, created_at
                FROM content_series_items WHERE series_id = ?
                ORDER BY sort_order ASC, id ASC LIMIT 200
                """, seriesId);
    }

    @Transactional
    public Map<String, Object> setRelationshipTier(Long ownerUserId, Long targetUserId, String rawTier) {
        if (ownerUserId.equals(targetUserId)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Cannot set relationship tier for yourself");
        }
        String tier = (rawTier == null || rawTier.isBlank()) ? "FOLLOW" : rawTier.trim().toUpperCase(Locale.ROOT);
        if (!VALID_TIERS.contains(tier)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid relationship tier: " + tier);
        }
        long id = com.baomidou.mybatisplus.core.toolkit.IdWorker.getId();
        jdbcTemplate.update("""
                INSERT INTO user_relationship_tiers (id, owner_user_id, target_user_id, tier, updated_at)
                VALUES (?, ?, ?, ?, NOW())
                ON CONFLICT (owner_user_id, target_user_id)
                DO UPDATE SET tier = EXCLUDED.tier, updated_at = NOW()
                """, id, ownerUserId, targetUserId, tier);
        return Map.of("ownerUserId", ownerUserId, "targetUserId", targetUserId, "tier", tier,
                "updatedAt", OffsetDateTime.now().toString());
    }

    public List<Map<String, Object>> listRelationshipTiers(Long ownerUserId, String tierFilter) {
        if (tierFilter != null && !tierFilter.isBlank()) {
            return jdbcTemplate.queryForList(
                    "SELECT target_user_id, tier, updated_at FROM user_relationship_tiers WHERE owner_user_id = ? AND tier = ? ORDER BY updated_at DESC LIMIT 200",
                    ownerUserId, tierFilter.trim().toUpperCase(Locale.ROOT));
        }
        return jdbcTemplate.queryForList(
                "SELECT target_user_id, tier, updated_at FROM user_relationship_tiers WHERE owner_user_id = ? ORDER BY updated_at DESC LIMIT 200",
                ownerUserId);
    }
}
