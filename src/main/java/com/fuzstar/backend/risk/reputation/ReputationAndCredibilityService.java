package com.fuzstar.backend.risk.reputation;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Pillar 4: Dynamic user reputation ladder (PROBATION / STANDARD / TRUSTED) and reporter credibility anti-abuse.
 */
@Service
public class ReputationAndCredibilityService {

    private final JdbcTemplate jdbcTemplate;
    private final DynamicConfigService configService;

    public ReputationAndCredibilityService(JdbcTemplate jdbcTemplate, DynamicConfigService configService) {
        this.jdbcTemplate = jdbcTemplate;
        this.configService = configService;
    }

    public Map<String, Object> getUserReputation(Long userId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT user_id, score, tier, last_reason, updated_at FROM user_reputation_scores WHERE user_id = ?",
                userId);
        if (rows.isEmpty()) {
            return Map.of("userId", userId, "score", 50, "tier", "STANDARD", "lastReason", "default");
        }
        return rows.get(0);
    }

    @Transactional
    public Map<String, Object> adjustReputation(Long userId, int delta, String reason) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT score FROM user_reputation_scores WHERE user_id = ?", userId);
        int current = rows.isEmpty() ? 50 : ((Number) rows.get(0).get("score")).intValue();
        int next = Math.max(0, Math.min(100, current + delta));
        String tier = resolveTier(next);
        jdbcTemplate.update("""
                INSERT INTO user_reputation_scores (user_id, score, tier, last_reason, updated_at)
                VALUES (?, ?, ?, ?, NOW())
                ON CONFLICT (user_id)
                DO UPDATE SET score = EXCLUDED.score, tier = EXCLUDED.tier, last_reason = EXCLUDED.last_reason, updated_at = NOW()
                """, userId, next, tier, reason == null ? "" : reason.trim());
        return Map.of("userId", userId, "score", next, "tier", tier);
    }

    public String resolveTier(int score) {
        int probation = configService.getInt("reputation.probation_threshold", 40);
        int trusted = configService.getInt("reputation.trusted_threshold", 80);
        if (score < probation) return "PROBATION";
        if (score >= trusted) return "TRUSTED";
        return "STANDARD";
    }

    public void assertCanReport(Long reporterUserId) {
        if (reporterUserId == null) {
            return;
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT muted_until FROM reporter_credibility WHERE user_id = ?", reporterUserId);
        if (rows.isEmpty()) {
            return;
        }
        Object raw = rows.get(0).get("muted_until");
        if (raw instanceof java.sql.Timestamp ts && ts.toInstant().isAfter(java.time.Instant.now())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Reporting privilege temporarily suspended due to abuse");
        }
        if (raw instanceof OffsetDateTime odt && odt.isAfter(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Reporting privilege temporarily suspended due to abuse");
        }
    }

    @Transactional
    public Map<String, Object> recordReportOutcome(Long reporterUserId, boolean valid) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT valid_reports, false_reports FROM reporter_credibility WHERE user_id = ?", reporterUserId);
        int v = rows.isEmpty() ? 0 : ((Number) rows.get(0).get("valid_reports")).intValue();
        int f = rows.isEmpty() ? 0 : ((Number) rows.get(0).get("false_reports")).intValue();
        if (valid) v++; else f++;
        double weight = Math.max(0.1, Math.min(2.0, (v + 1.0) / (v + f + 1.0) * 1.5));

        int maxFalse = Math.max(1, configService.getInt("moderation.reporter.max_false_reports_before_mute", 5));
        int muteDays = Math.max(1, configService.getInt("moderation.reporter.mute_days", 7));
        OffsetDateTime mutedUntil = (!valid && f >= maxFalse) ? OffsetDateTime.now().plusDays(muteDays) : null;

        jdbcTemplate.update("""
                INSERT INTO reporter_credibility (user_id, valid_reports, false_reports, weight, muted_until, updated_at)
                VALUES (?, ?, ?, ?, ?, NOW())
                ON CONFLICT (user_id)
                DO UPDATE SET valid_reports = EXCLUDED.valid_reports, false_reports = EXCLUDED.false_reports,
                              weight = EXCLUDED.weight, muted_until = COALESCE(EXCLUDED.muted_until, reporter_credibility.muted_until),
                              updated_at = NOW()
                """, reporterUserId, v, f, weight, mutedUntil);
        return Map.of("userId", reporterUserId, "validReports", v, "falseReports", f, "weight", weight,
                "mutedUntil", mutedUntil == null ? "" : mutedUntil.toString());
    }
}
