package com.fuzstar.backend.community.logic;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.community.logic.mapper.ContentSeriesItemMapper;
import com.fuzstar.backend.community.logic.mapper.ContentSeriesMapper;
import com.fuzstar.backend.community.logic.mapper.ContentWarningMapper;
import com.fuzstar.backend.community.logic.mapper.UserRelationshipTierMapper;
import com.fuzstar.backend.community.logic.model.ContentSeries;
import com.fuzstar.backend.community.logic.model.ContentSeriesItem;
import com.fuzstar.backend.community.logic.model.ContentWarning;
import com.fuzstar.backend.community.logic.model.UserRelationshipTier;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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

    private final ContentWarningMapper warningMapper;
    private final ContentSeriesMapper seriesMapper;
    private final ContentSeriesItemMapper seriesItemMapper;
    private final UserRelationshipTierMapper tierMapper;
    private final DynamicConfigService configService;

    public CommunityDeepLogicService(ContentWarningMapper warningMapper,
                                     ContentSeriesMapper seriesMapper,
                                     ContentSeriesItemMapper seriesItemMapper,
                                     UserRelationshipTierMapper tierMapper,
                                     DynamicConfigService configService) {
        this.warningMapper = warningMapper;
        this.seriesMapper = seriesMapper;
        this.seriesItemMapper = seriesItemMapper;
        this.tierMapper = tierMapper;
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
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        ContentWarning existing = warningMapper.selectOne(new LambdaQueryWrapper<ContentWarning>()
                .eq(ContentWarning::getTargetType, normType)
                .eq(ContentWarning::getTargetId, targetId));
        if (existing == null) {
            ContentWarning entity = new ContentWarning();
            entity.setId(IdWorker.getId());
            entity.setTargetType(normType);
            entity.setTargetId(targetId);
            entity.setCwTags(normalized);
            entity.setSummaryNote(note);
            entity.setCreatedBy(userId);
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            warningMapper.insert(entity);
        } else {
            existing.setCwTags(normalized);
            existing.setSummaryNote(note);
            existing.setUpdatedAt(now);
            warningMapper.updateById(existing);
        }
        return Map.of("targetType", normType, "targetId", targetId, "cwTags", normalized, "summaryNote", note);
    }

    public Map<String, Object> getContentWarning(String targetType, Long targetId) {
        ContentWarning row = warningMapper.selectOne(new LambdaQueryWrapper<ContentWarning>()
                .eq(ContentWarning::getTargetType, targetType.trim().toUpperCase(Locale.ROOT))
                .eq(ContentWarning::getTargetId, targetId));
        if (row == null) {
            return Map.of();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("target_type", row.getTargetType());
        out.put("target_id", row.getTargetId());
        out.put("cw_tags", row.getCwTags() == null ? List.of() : row.getCwTags());
        out.put("summary_note", row.getSummaryNote());
        out.put("updated_at", row.getUpdatedAt());
        return out;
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
        long id = IdWorker.getId();
        String vis = (visibility == null || visibility.isBlank()) ? "PUBLIC" : visibility.trim().toUpperCase(Locale.ROOT);
        String cleanTitle = title.trim();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        ContentSeries entity = new ContentSeries();
        entity.setId(id);
        entity.setOwnerUserId(ownerId);
        entity.setTitle(cleanTitle);
        entity.setDescription(description == null ? "" : description.trim());
        entity.setVisibility(vis);
        entity.setStatus(normStatus);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        seriesMapper.insert(entity);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("ownerUserId", ownerId);
        out.put("title", cleanTitle);
        out.put("visibility", vis);
        out.put("status", normStatus);
        return out;
    }

    @Transactional
    public Map<String, Object> addSeriesItem(Long actorId, Long seriesId, String itemType, Long itemId,
                                             String chapterLabel, int sortOrder) {
        ContentSeries series = seriesMapper.selectById(seriesId);
        if (series == null || series.getOwnerUserId() == null || !series.getOwnerUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only series owner can add items");
        }
        String normType = (itemType == null || itemType.isBlank()) ? "ARTWORK" : itemType.trim().toUpperCase(Locale.ROOT);
        String label = chapterLabel == null ? "" : chapterLabel.trim();

        ContentSeriesItem existing = seriesItemMapper.selectOne(new LambdaQueryWrapper<ContentSeriesItem>()
                .eq(ContentSeriesItem::getSeriesId, seriesId)
                .eq(ContentSeriesItem::getItemType, normType)
                .eq(ContentSeriesItem::getItemId, itemId));
        if (existing == null) {
            ContentSeriesItem entity = new ContentSeriesItem();
            entity.setId(IdWorker.getId());
            entity.setSeriesId(seriesId);
            entity.setItemType(normType);
            entity.setItemId(itemId);
            entity.setChapterLabel(label);
            entity.setSortOrder(sortOrder);
            entity.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
            seriesItemMapper.insert(entity);
        } else {
            existing.setChapterLabel(label);
            existing.setSortOrder(sortOrder);
            seriesItemMapper.updateById(existing);
        }
        return Map.of("seriesId", seriesId, "itemType", normType, "itemId", itemId, "sortOrder", sortOrder);
    }

    public List<Map<String, Object>> listSeriesItems(Long seriesId) {
        return seriesItemMapper.selectList(new LambdaQueryWrapper<ContentSeriesItem>()
                        .eq(ContentSeriesItem::getSeriesId, seriesId)
                        .orderByAsc(ContentSeriesItem::getSortOrder)
                        .orderByAsc(ContentSeriesItem::getId)
                        .last("LIMIT 200"))
                .stream()
                .map(i -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("item_type", i.getItemType());
                    row.put("item_id", i.getItemId());
                    row.put("chapter_label", i.getChapterLabel());
                    row.put("sort_order", i.getSortOrder());
                    row.put("created_at", i.getCreatedAt());
                    return row;
                })
                .toList();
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
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        UserRelationshipTier existing = tierMapper.selectOne(new LambdaQueryWrapper<UserRelationshipTier>()
                .eq(UserRelationshipTier::getOwnerUserId, ownerUserId)
                .eq(UserRelationshipTier::getTargetUserId, targetUserId));
        if (existing == null) {
            UserRelationshipTier entity = new UserRelationshipTier();
            entity.setId(IdWorker.getId());
            entity.setOwnerUserId(ownerUserId);
            entity.setTargetUserId(targetUserId);
            entity.setTier(tier);
            entity.setUpdatedAt(now);
            tierMapper.insert(entity);
        } else {
            existing.setTier(tier);
            existing.setUpdatedAt(now);
            tierMapper.updateById(existing);
        }
        return Map.of("ownerUserId", ownerUserId, "targetUserId", targetUserId, "tier", tier,
                "updatedAt", now.toString());
    }

    public List<Map<String, Object>> listRelationshipTiers(Long ownerUserId, String tierFilter) {
        LambdaQueryWrapper<UserRelationshipTier> q = new LambdaQueryWrapper<UserRelationshipTier>()
                .eq(UserRelationshipTier::getOwnerUserId, ownerUserId);
        if (tierFilter != null && !tierFilter.isBlank()) {
            q.eq(UserRelationshipTier::getTier, tierFilter.trim().toUpperCase(Locale.ROOT));
        }
        return tierMapper.selectList(q.orderByDesc(UserRelationshipTier::getUpdatedAt).last("LIMIT 200"))
                .stream()
                .map(t -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("target_user_id", t.getTargetUserId());
                    row.put("tier", t.getTier());
                    row.put("updated_at", t.getUpdatedAt());
                    return row;
                })
                .toList();
    }
}
