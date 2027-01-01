package com.fuzstar.backend.social.preference;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.time.AppTimeService;
import com.fuzstar.backend.social.preference.mapper.NotificationPreferenceMapper;
import com.fuzstar.backend.social.preference.model.NotificationPreference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pillar 5: Per-channel notification preferences, quiet hours (DND), and digest mode.
 */
@Service("v39NotificationPreferenceService")
public class NotificationPreferenceService {

    private static final Set<String> VALID_DIGEST = Set.of("INSTANT", "DAILY", "OFF");

    private final NotificationPreferenceMapper preferenceMapper;
    private final AppTimeService appTimeService;

    public NotificationPreferenceService(NotificationPreferenceMapper preferenceMapper,
                                         AppTimeService appTimeService) {
        this.preferenceMapper = preferenceMapper;
        this.appTimeService = appTimeService;
    }

    public Map<String, Object> getMyPreferences(Long userId) {
        NotificationPreference pref = preferenceMapper.selectById(userId);
        if (pref == null) {
            return Map.of(
                    "user_id", userId,
                    "interaction_enabled", true,
                    "moderation_enabled", true,
                    "dm_enabled", true,
                    "system_enabled", true,
                    "campaign_enabled", true,
                    "dnd_enabled", false,
                    "dnd_start_hour", 23,
                    "dnd_end_hour", 7,
                    "digest_mode", "INSTANT"
            );
        }
        return toMap(pref);
    }

    @Transactional
    public Map<String, Object> updatePreferences(Long userId,
                                                 Boolean interaction, Boolean moderation, Boolean dm,
                                                 Boolean system, Boolean campaign,
                                                 Boolean dndEnabled, Integer dndStartHour, Integer dndEndHour,
                                                 String rawDigestMode) {
        String digest = (rawDigestMode == null || rawDigestMode.isBlank()) ? "INSTANT" : rawDigestMode.trim().toUpperCase(Locale.ROOT);
        if (!VALID_DIGEST.contains(digest)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid digestMode: " + digest);
        }
        int start = dndStartHour == null ? 23 : Math.max(0, Math.min(23, dndStartHour));
        int end = dndEndHour == null ? 7 : Math.max(0, Math.min(23, dndEndHour));

        NotificationPreference existing = preferenceMapper.selectById(userId);
        NotificationPreference entity = existing == null ? new NotificationPreference() : existing;
        entity.setUserId(userId);
        entity.setInteractionEnabled(interaction == null || interaction);
        entity.setModerationEnabled(moderation == null || moderation);
        entity.setDmEnabled(dm == null || dm);
        entity.setSystemEnabled(system == null || system);
        entity.setCampaignEnabled(campaign == null || campaign);
        entity.setDndEnabled(Boolean.TRUE.equals(dndEnabled));
        entity.setDndStartHour(start);
        entity.setDndEndHour(end);
        entity.setDigestMode(digest);
        entity.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));

        if (existing == null) {
            preferenceMapper.insert(entity);
        } else {
            preferenceMapper.updateById(entity);
        }
        return toMap(entity);
    }

    public static boolean isWithinQuietHours(int currentHour, int startHour, int endHour) {
        if (startHour == endHour) return false;
        if (startHour < endHour) {
            return currentHour >= startHour && currentHour < endHour;
        }
        return currentHour >= startHour || currentHour < endHour;
    }

    public boolean shouldDeliverNow(Long userId) {
        Map<String, Object> prefs = getMyPreferences(userId);
        if (!Boolean.TRUE.equals(prefs.get("dnd_enabled"))) {
            return true;
        }
        int start = ((Number) prefs.get("dnd_start_hour")).intValue();
        int end = ((Number) prefs.get("dnd_end_hour")).intValue();
        int currentHour = LocalTime.ofInstant(appTimeService.nowInstant(), appTimeService.businessZone()).getHour();
        return !isWithinQuietHours(currentHour, start, end);
    }

    private static Map<String, Object> toMap(NotificationPreference p) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("user_id", p.getUserId());
        row.put("interaction_enabled", p.getInteractionEnabled());
        row.put("moderation_enabled", p.getModerationEnabled());
        row.put("dm_enabled", p.getDmEnabled());
        row.put("system_enabled", p.getSystemEnabled());
        row.put("campaign_enabled", p.getCampaignEnabled());
        row.put("dnd_enabled", p.getDndEnabled());
        row.put("dnd_start_hour", p.getDndStartHour());
        row.put("dnd_end_hour", p.getDndEndHour());
        row.put("digest_mode", p.getDigestMode());
        row.put("updated_at", p.getUpdatedAt());
        return row;
    }
}
