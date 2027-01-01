package com.fuzstar.backend.risk.reputation;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.risk.reputation.mapper.ReporterCredibilityMapper;
import com.fuzstar.backend.risk.reputation.mapper.UserReputationScoreMapper;
import com.fuzstar.backend.risk.reputation.model.ReporterCredibility;
import com.fuzstar.backend.risk.reputation.model.UserReputationScore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pillar 4: Dynamic user reputation ladder (PROBATION / STANDARD / TRUSTED) and reporter credibility anti-abuse.
 */
@Service
public class ReputationAndCredibilityService {

    private final UserReputationScoreMapper reputationMapper;
    private final ReporterCredibilityMapper credibilityMapper;
    private final DynamicConfigService configService;

    public ReputationAndCredibilityService(UserReputationScoreMapper reputationMapper,
                                            ReporterCredibilityMapper credibilityMapper,
                                            DynamicConfigService configService) {
        this.reputationMapper = reputationMapper;
        this.credibilityMapper = credibilityMapper;
        this.configService = configService;
    }

    public Map<String, Object> getUserReputation(Long userId) {
        UserReputationScore row = reputationMapper.selectById(userId);
        if (row == null) {
            return Map.of("userId", userId, "score", 50, "tier", "STANDARD", "lastReason", "default");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("user_id", row.getUserId());
        result.put("score", row.getScore());
        result.put("tier", row.getTier());
        result.put("last_reason", row.getLastReason());
        result.put("updated_at", row.getUpdatedAt());
        return result;
    }

    @Transactional
    public Map<String, Object> adjustReputation(Long userId, int delta, String reason) {
        UserReputationScore existing = reputationMapper.selectById(userId);
        int current = existing == null || existing.getScore() == null ? 50 : existing.getScore();
        int next = Math.max(0, Math.min(100, current + delta));
        String tier = resolveTier(next);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        UserReputationScore entity = existing == null ? new UserReputationScore() : existing;
        entity.setUserId(userId);
        entity.setScore(next);
        entity.setTier(tier);
        entity.setLastReason(reason == null ? "" : reason.trim());
        entity.setUpdatedAt(now);
        if (existing == null) {
            reputationMapper.insert(entity);
        } else {
            reputationMapper.updateById(entity);
        }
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
        ReporterCredibility row = credibilityMapper.selectById(reporterUserId);
        if (row == null || row.getMutedUntil() == null) {
            return;
        }
        if (row.getMutedUntil().isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Reporting privilege temporarily suspended due to abuse");
        }
    }

    @Transactional
    public Map<String, Object> recordReportOutcome(Long reporterUserId, boolean valid) {
        ReporterCredibility existing = credibilityMapper.selectById(reporterUserId);
        int v = existing == null || existing.getValidReports() == null ? 0 : existing.getValidReports();
        int f = existing == null || existing.getFalseReports() == null ? 0 : existing.getFalseReports();
        if (valid) v++; else f++;
        double weight = Math.max(0.1, Math.min(2.0, (v + 1.0) / (v + f + 1.0) * 1.5));

        int maxFalse = Math.max(1, configService.getInt("moderation.reporter.max_false_reports_before_mute", 5));
        int muteDays = Math.max(1, configService.getInt("moderation.reporter.mute_days", 7));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime mutedUntil = (!valid && f >= maxFalse) ? now.plusDays(muteDays) : null;

        ReporterCredibility entity = existing == null ? new ReporterCredibility() : existing;
        entity.setUserId(reporterUserId);
        entity.setValidReports(v);
        entity.setFalseReports(f);
        entity.setWeight(weight);
        if (mutedUntil != null) {
            entity.setMutedUntil(mutedUntil);
        }
        entity.setUpdatedAt(now);
        if (existing == null) {
            credibilityMapper.insert(entity);
        } else {
            credibilityMapper.updateById(entity);
        }
        return Map.of("userId", reporterUserId, "validReports", v, "falseReports", f, "weight", weight,
                "mutedUntil", mutedUntil == null ? "" : mutedUntil.toString());
    }
}
