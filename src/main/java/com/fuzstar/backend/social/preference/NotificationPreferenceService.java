package com.fuzstar.backend.social.preference;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pillar 5: Per-channel notification preferences, quiet hours (DND), and digest mode.
 */
@Service("v39NotificationPreferenceService")
public class NotificationPreferenceService {

    private static final Set<String> VALID_DIGEST = Set.of("INSTANT", "DAILY", "OFF");
    private final JdbcTemplate jdbcTemplate;

    public NotificationPreferenceService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Map<String, Object> getMyPreferences(Long userId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM notification_preferences WHERE user_id = ?", userId);
        if (rows.isEmpty()) {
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
        return rows.get(0);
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
        jdbcTemplate.update("""
                INSERT INTO notification_preferences (
                    user_id, interaction_enabled, moderation_enabled, dm_enabled, system_enabled, campaign_enabled,
                    dnd_enabled, dnd_start_hour, dnd_end_hour, digest_mode, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW())
                ON CONFLICT (user_id) DO UPDATE SET
                    interaction_enabled = EXCLUDED.interaction_enabled,
                    moderation_enabled = EXCLUDED.moderation_enabled,
                    dm_enabled = EXCLUDED.dm_enabled,
                    system_enabled = EXCLUDED.system_enabled,
                    campaign_enabled = EXCLUDED.campaign_enabled,
                    dnd_enabled = EXCLUDED.dnd_enabled,
                    dnd_start_hour = EXCLUDED.dnd_start_hour,
                    dnd_end_hour = EXCLUDED.dnd_end_hour,
                    digest_mode = EXCLUDED.digest_mode,
                    updated_at = NOW()
                """,
                userId,
                interaction == null || interaction,
                moderation == null || moderation,
                dm == null || dm,
                system == null || system,
                campaign == null || campaign,
                Boolean.TRUE.equals(dndEnabled),
                start, end, digest);
        return getMyPreferences(userId);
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
        return !isWithinQuietHours(LocalTime.now().getHour(), start, end);
    }
}
