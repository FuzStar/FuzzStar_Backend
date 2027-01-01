package com.fuzstar.backend.creator.schedule.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.creator.schedule.mapper.CreatorCommissionProfileMapper;
import com.fuzstar.backend.creator.schedule.mapper.CreatorScheduleSlotMapper;
import com.fuzstar.backend.creator.schedule.mapper.CreatorStatusSubscriptionMapper;
import com.fuzstar.backend.creator.schedule.model.CreatorCommissionProfile;
import com.fuzstar.backend.creator.schedule.model.CreatorScheduleSlot;
import com.fuzstar.backend.creator.schedule.model.CreatorStatusSubscription;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class CreatorScheduleService {

    private static final Set<String> VALID_ROLES = Set.of("FURSUIT_MAKER", "ARTIST", "PROP_MAKER");
    private static final Set<String> VALID_LIGHTS = Set.of("OPEN", "WAITLIST", "CLOSED", "PAUSED");
    private static final Set<String> VALID_STAGES = Set.of("QUEUED", "DESIGN", "WIP", "REVIEW", "COMPLETED", "CANCELLED");

    private final CreatorCommissionProfileMapper profileMapper;
    private final CreatorScheduleSlotMapper slotMapper;
    private final CreatorStatusSubscriptionMapper subMapper;
    private final DynamicConfigService configService;
    private final JsonMapper jsonMapper;

    public CreatorScheduleService(CreatorCommissionProfileMapper profileMapper,
                                  CreatorScheduleSlotMapper slotMapper,
                                  CreatorStatusSubscriptionMapper subMapper,
                                  DynamicConfigService configService,
                                  JsonMapper jsonMapper) {
        this.profileMapper = profileMapper;
        this.slotMapper = slotMapper;
        this.subMapper = subMapper;
        this.configService = configService;
        this.jsonMapper = jsonMapper;
    }

    private void requireEnabled() {
        if (!configService.getBoolean("feature.creator_schedule.enabled", true)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Creator schedule board feature is disabled");
        }
    }

    @Transactional
    public CreatorCommissionProfile upsertProfile(Long userId, String roleType, String statusLight,
                                                  Integer priceMinHint, Integer priceMaxHint,
                                                  String currencyHint, Integer leadTimeWeeks,
                                                  String termsUrl, List<String> externalLinks, String note) {
        requireEnabled();
        String role = roleType == null ? "ARTIST" : roleType.trim().toUpperCase(Locale.ROOT);
        if (!VALID_ROLES.contains(role)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid roleType: " + role);
        }
        String light = statusLight == null ? "CLOSED" : statusLight.trim().toUpperCase(Locale.ROOT);
        if (!VALID_LIGHTS.contains(light)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid statusLight: " + light);
        }
        if (termsUrl != null && !termsUrl.isBlank()) {
            validateExternalUrl(termsUrl);
        }
        List<String> safeLinks = externalLinks == null ? List.of() : externalLinks;
        for (String link : safeLinks) {
            if (link != null && !link.isBlank()) {
                validateExternalUrl(link);
            }
        }

        String linksJson = jsonMapper.writeValueAsString(safeLinks);
        CreatorCommissionProfile existing = profileMapper.selectById(userId);
        OffsetDateTime now = OffsetDateTime.now();
        if (existing == null) {
            existing = new CreatorCommissionProfile();
            existing.setUserId(userId);
            existing.setRoleType(role);
            existing.setStatusLight(light);
            existing.setPriceMinHint(priceMinHint);
            existing.setPriceMaxHint(priceMaxHint);
            existing.setCurrencyHint((currencyHint == null || currencyHint.isBlank()) ? "CNY" : currencyHint.trim().toUpperCase(Locale.ROOT));
            existing.setLeadTimeWeeks(leadTimeWeeks);
            existing.setTermsUrl(termsUrl == null ? "" : termsUrl.trim());
            existing.setExternalLinksJson(linksJson);
            existing.setNote(note == null ? "" : note.trim());
            existing.setUpdatedAt(now);
            profileMapper.insert(existing);
            return existing;
        }
        existing.setRoleType(role);
        existing.setStatusLight(light);
        existing.setPriceMinHint(priceMinHint);
        existing.setPriceMaxHint(priceMaxHint);
        if (currencyHint != null && !currencyHint.isBlank()) {
            existing.setCurrencyHint(currencyHint.trim().toUpperCase(Locale.ROOT));
        }
        existing.setLeadTimeWeeks(leadTimeWeeks);
        existing.setTermsUrl(termsUrl == null ? "" : termsUrl.trim());
        existing.setExternalLinksJson(linksJson);
        existing.setNote(note == null ? "" : note.trim());
        existing.setUpdatedAt(now);
        profileMapper.updateById(existing);
        return existing;
    }

    public Map<String, Object> getBoard(Long creatorId, boolean includePrivate) {
        requireEnabled();
        CreatorCommissionProfile profile = profileMapper.selectById(creatorId);
        LambdaQueryWrapper<CreatorScheduleSlot> wrapper = new LambdaQueryWrapper<CreatorScheduleSlot>()
                .eq(CreatorScheduleSlot::getCreatorId, creatorId)
                .orderByAsc(CreatorScheduleSlot::getSortOrder);
        if (!includePrivate) {
            wrapper.eq(CreatorScheduleSlot::getIsPublic, true);
        }
        List<CreatorScheduleSlot> slots = slotMapper.selectList(wrapper);
        Long subscriberCount = subMapper.selectCount(new LambdaQueryWrapper<CreatorStatusSubscription>()
                .eq(CreatorStatusSubscription::getCreatorId, creatorId));
        return Map.of(
                "creatorId", creatorId,
                "profile", profile == null ? Map.of() : profile,
                "slots", slots,
                "subscriberCount", subscriberCount == null ? 0L : subscriberCount
        );
    }

    @Transactional
    public CreatorScheduleSlot addSlot(Long creatorId, String slotLabel, String stage,
                                    Integer progressPercent, String estimatedMonth,
                                    Boolean isPublic, Integer sortOrder) {
        requireEnabled();
        int maxSlots = Math.max(1, configService.getInt("creator_schedule.max_queue_slots", 50));
        Long count = slotMapper.selectCount(new LambdaQueryWrapper<CreatorScheduleSlot>()
                .eq(CreatorScheduleSlot::getCreatorId, creatorId));
        if (count != null && count >= maxSlots) {
            throw new BusinessException(ErrorCode.CONFLICT, "Queue slot limit reached: " + maxSlots);
        }
        String normalizedStage = stage == null ? "QUEUED" : stage.trim().toUpperCase(Locale.ROOT);
        if (!VALID_STAGES.contains(normalizedStage)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid stage: " + normalizedStage);
        }
        int pct = progressPercent == null ? 0 : Math.max(0, Math.min(100, progressPercent));
        OffsetDateTime now = OffsetDateTime.now();
        CreatorScheduleSlot slot = new CreatorScheduleSlot();
        slot.setCreatorId(creatorId);
        slot.setSlotLabel(slotLabel.trim());
        slot.setStage(normalizedStage);
        slot.setProgressPercent(pct);
        slot.setEstimatedMonth(estimatedMonth == null ? "" : estimatedMonth.trim());
        slot.setIsPublic(isPublic == null || isPublic);
        slot.setSortOrder(sortOrder == null ? 0 : sortOrder);
        slot.setCreatedAt(now);
        slot.setUpdatedAt(now);
        slotMapper.insert(slot);
        return slot;
    }

    @Transactional
    public CreatorScheduleSlot updateSlot(Long creatorId, Long slotId, String stage, Integer progressPercent, Boolean isPublic) {
        requireEnabled();
        CreatorScheduleSlot slot = slotMapper.selectById(slotId);
        if (slot == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Queue slot not found");
        }
        if (!slot.getCreatorId().equals(creatorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Cannot modify another creator's queue slot");
        }
        if (stage != null && !stage.isBlank()) {
            String normalizedStage = stage.trim().toUpperCase(Locale.ROOT);
            if (!VALID_STAGES.contains(normalizedStage)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid stage: " + normalizedStage);
            }
            slot.setStage(normalizedStage);
        }
        if (progressPercent != null) {
            slot.setProgressPercent(Math.max(0, Math.min(100, progressPercent)));
        }
        if (isPublic != null) {
            slot.setIsPublic(isPublic);
        }
        slot.setUpdatedAt(OffsetDateTime.now());
        slotMapper.updateById(slot);
        return slot;
    }

    @Transactional
    public void deleteSlot(Long creatorId, Long slotId) {
        requireEnabled();
        CreatorScheduleSlot slot = slotMapper.selectById(slotId);
        if (slot == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Queue slot not found");
        }
        if (!slot.getCreatorId().equals(creatorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Cannot delete another creator's queue slot");
        }
        slotMapper.deleteById(slotId);
    }

    @Transactional
    public void subscribe(Long subscriberId, Long creatorId) {
        requireEnabled();
        CreatorStatusSubscription existing = subMapper.selectOne(new LambdaQueryWrapper<CreatorStatusSubscription>()
                .eq(CreatorStatusSubscription::getCreatorId, creatorId)
                .eq(CreatorStatusSubscription::getSubscriberId, subscriberId));
        if (existing != null) {
            return;
        }
        CreatorStatusSubscription sub = new CreatorStatusSubscription();
        sub.setCreatorId(creatorId);
        sub.setSubscriberId(subscriberId);
        sub.setCreatedAt(OffsetDateTime.now());
        subMapper.insert(sub);
    }

    @Transactional
    public void unsubscribe(Long subscriberId, Long creatorId) {
        subMapper.delete(new LambdaQueryWrapper<CreatorStatusSubscription>()
                .eq(CreatorStatusSubscription::getCreatorId, creatorId)
                .eq(CreatorStatusSubscription::getSubscriberId, subscriberId));
    }

    private void validateExternalUrl(String url) {
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid external URL: " + url);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "External link must use HTTPS: " + url);
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        List<String> allowed = getAllowedDomains();
        boolean ok = allowed.stream().anyMatch(d -> {
            String dom = d.toLowerCase(Locale.ROOT);
            return host.equals(dom) || host.endsWith("." + dom);
        });
        if (!ok) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "External link domain not allowlisted: " + host);
        }
    }

    public List<String> getAllowedDomains() {
        String raw = configService.getString("creator_schedule.allowed_external_domains",
                "[\"mihuashi.com\",\"bilibili.com\",\"x.com\",\"twitter.com\",\"weibo.com\",\"pixiv.net\",\"booth.pm\"]");
        try {
            return jsonMapper.readValue(raw, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of("mihuashi.com", "bilibili.com", "x.com", "twitter.com", "weibo.com");
        }
    }
}
