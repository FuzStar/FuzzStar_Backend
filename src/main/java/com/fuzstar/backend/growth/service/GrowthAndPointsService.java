package com.fuzstar.backend.growth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.community.mapper.CommunityBadgeMapper;
import com.fuzstar.backend.community.mapper.UserBadgeMapper;
import com.fuzstar.backend.community.model.CommunityBadge;
import com.fuzstar.backend.community.model.UserBadge;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import com.fuzstar.backend.growth.mapper.GrowthLevelConfigMapper;
import com.fuzstar.backend.growth.mapper.UserGrowthAccountMapper;
import com.fuzstar.backend.growth.mapper.UserPointLedgerMapper;
import com.fuzstar.backend.growth.model.GrowthLevelConfig;
import com.fuzstar.backend.growth.model.UserGrowthAccount;
import com.fuzstar.backend.growth.model.UserPointLedger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/**
 * Fully configurable XP, level curve, streak bonus, daily cap, and points ledger service.
 */
@Service
public class GrowthAndPointsService {

    private final UserGrowthAccountMapper accountMapper;
    private final UserPointLedgerMapper ledgerMapper;
    private final GrowthLevelConfigMapper levelMapper;
    private final DynamicConfigService configService;
    @Autowired(required = false)
    private CommunityBadgeMapper communityBadgeMapper;
    @Autowired(required = false)
    private UserBadgeMapper userBadgeMapper;

    public GrowthAndPointsService(UserGrowthAccountMapper accountMapper,
                                  UserPointLedgerMapper ledgerMapper,
                                  GrowthLevelConfigMapper levelMapper,
                                  DynamicConfigService configService) {
        this.accountMapper = accountMapper;
        this.ledgerMapper = ledgerMapper;
        this.levelMapper = levelMapper;
        this.configService = configService;
    }

    @Transactional
    public Map<String, Object> dailyCheckin(Long userId) {
        assertEnabled();
        UserGrowthAccount acc = getOrCreateAccount(userId);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (today.equals(acc.getLastCheckinDate())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Already checked in today");
        }
        int streak = (acc.getLastCheckinDate() != null && acc.getLastCheckinDate().equals(today.minusDays(1)))
                ? (acc.getDailyStreak() == null ? 0 : acc.getDailyStreak()) + 1
                : 1;
        long baseXp = Math.max(0L, configService.getLong("growth.reward.daily_checkin_xp"));
        long basePts = Math.max(0L, configService.getLong("growth.reward.daily_checkin_points"));
        int interval = Math.max(1, configService.getInt("growth.reward.streak_bonus_interval_days"));
        long bonusPts = (streak % interval == 0)
                ? Math.max(0L, configService.getLong("growth.reward.streak_bonus_points"))
                : 0L;

        int updatedRows = accountMapper.update(null, new UpdateWrapper<UserGrowthAccount>()
                .eq("user_id", userId)
                .and(w -> w.isNull("last_checkin_date")
                        .or()
                        .lt("last_checkin_date", today))
                .set("daily_streak", streak)
                .set("last_checkin_date", today)
                .set("updated_at", OffsetDateTime.now()));
        if (updatedRows == 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "Already checked in today");
        }
        acc.setDailyStreak(streak);
        acc.setLastCheckinDate(today);

        UserPointLedger ledger = awardAction(userId, "DAILY_CHECKIN", baseXp, basePts + bonusPts,
                "CHECKIN", today.toString(), "streak=" + streak);
        UserGrowthAccount updated = getOrCreateAccount(userId);
        return Map.of(
                "streak", streak,
                "bonusPoints", bonusPts,
                "awardedXp", ledger.getXpDelta(),
                "awardedPoints", ledger.getPointsDelta(),
                "account", updated
        );
    }

    @Transactional
    public UserPointLedger awardAction(Long userId, String actionCode, long requestedXp, long requestedPoints,
                                       String refType, String refId, String note) {
        assertEnabled();
        OffsetDateTime dayStart = LocalDate.now(ZoneOffset.UTC).atStartOfDay().atOffset(ZoneOffset.UTC);
        List<UserPointLedger> todayRows = ledgerMapper.selectList(new LambdaQueryWrapper<UserPointLedger>()
                .eq(UserPointLedger::getUserId, userId)
                .ge(UserPointLedger::getCreatedAt, dayStart));
        long earnedXpToday = todayRows.stream().mapToLong(r -> Math.max(0L, r.getXpDelta() == null ? 0L : r.getXpDelta())).sum();
        long earnedPtsToday = todayRows.stream().mapToLong(r -> Math.max(0L, r.getPointsDelta() == null ? 0L : r.getPointsDelta())).sum();

        long xpCap = Math.max(0L, configService.getLong("growth.xp.daily_cap"));
        long ptsCap = Math.max(0L, configService.getLong("growth.points.daily_cap"));

        long actualXp = requestedXp > 0 ? Math.min(requestedXp, Math.max(0L, xpCap - earnedXpToday)) : requestedXp;
        long actualPts = requestedPoints > 0 ? Math.min(requestedPoints, Math.max(0L, ptsCap - earnedPtsToday)) : requestedPoints;

        UserGrowthAccount acc = getOrCreateAccount(userId);
        long newXp = Math.max(0L, (acc.getTotalXp() == null ? 0L : acc.getTotalXp()) + actualXp);
        long newPts = Math.max(0L, (acc.getPointsBalance() == null ? 0L : acc.getPointsBalance()) + actualPts);
        acc.setTotalXp(newXp);
        acc.setPointsBalance(newPts);
        GrowthLevelConfig level = resolveLevel(newXp);
        acc.setCurrentLevel(level.getLevelNo());
        acc.setLevelTitle(level.getTitle());
        acc.setUpdatedAt(OffsetDateTime.now());
        accountMapper.updateById(acc);
        maybeGrantLevelBadge(userId, level);

        UserPointLedger ledger = new UserPointLedger();
        ledger.setUserId(userId);
        ledger.setActionCode(actionCode);
        ledger.setXpDelta(actualXp);
        ledger.setPointsDelta(actualPts);
        ledger.setRefType(refType == null ? "" : refType);
        ledger.setRefId(refId == null ? "" : refId);
        ledger.setNote(note == null ? "" : note);
        ledger.setCreatedAt(OffsetDateTime.now());
        ledgerMapper.insert(ledger);
        return ledger;
    }

    private void maybeGrantLevelBadge(Long userId, GrowthLevelConfig level) {
        if (level == null || level.getBadgeCode() == null || level.getBadgeCode().isBlank()
                || communityBadgeMapper == null || userBadgeMapper == null) {
            return;
        }
        CommunityBadge badge = communityBadgeMapper.selectOne(new LambdaQueryWrapper<CommunityBadge>()
                .eq(CommunityBadge::getCode, level.getBadgeCode().trim().toUpperCase())
                .eq(CommunityBadge::getEnabled, true)
                .last("LIMIT 1"));
        if (badge == null) {
            return;
        }
        Long exists = userBadgeMapper.selectCount(new LambdaQueryWrapper<UserBadge>()
                .eq(UserBadge::getUserId, userId)
                .eq(UserBadge::getBadgeId, badge.getId()));
        if (exists != null && exists > 0) {
            return;
        }
        UserBadge ub = new UserBadge();
        ub.setUserId(userId);
        ub.setBadgeId(badge.getId());
        ub.setGrantReason("AUTO_LEVEL_" + level.getLevelNo());
        ub.setPinned(false);
        ub.setGrantedAt(OffsetDateTime.now());
        userBadgeMapper.insert(ub);
    }

    public UserGrowthAccount getOrCreateAccount(Long userId) {
        UserGrowthAccount acc = accountMapper.selectById(userId);
        if (acc != null) {
            return acc;
        }
        GrowthLevelConfig lv1 = resolveLevel(0L);
        acc = new UserGrowthAccount();
        acc.setUserId(userId);
        acc.setTotalXp(0L);
        acc.setPointsBalance(0L);
        acc.setCurrentLevel(lv1.getLevelNo());
        acc.setLevelTitle(lv1.getTitle());
        acc.setDailyStreak(0);
        acc.setUpdatedAt(OffsetDateTime.now());
        accountMapper.insert(acc);
        return acc;
    }

    public List<UserPointLedger> listLedger(Long userId, int limit) {
        int safe = Math.max(1, Math.min(100, limit));
        return ledgerMapper.selectList(new LambdaQueryWrapper<UserPointLedger>()
                .eq(UserPointLedger::getUserId, userId)
                .orderByDesc(UserPointLedger::getCreatedAt)
                .last("LIMIT " + safe));
    }

    public List<GrowthLevelConfig> listLevels() {
        return levelMapper.selectList(new LambdaQueryWrapper<GrowthLevelConfig>()
                .orderByAsc(GrowthLevelConfig::getLevelNo));
    }

    @Transactional
    public GrowthLevelConfig upsertLevel(int levelNo, String title, long minXp, String badgeCode, String perksJson) {
        GrowthLevelConfig existing = levelMapper.selectById(levelNo);
        GrowthLevelConfig row = existing == null ? new GrowthLevelConfig() : existing;
        row.setLevelNo(levelNo);
        row.setTitle(title.trim());
        row.setMinXp(Math.max(0L, minXp));
        row.setBadgeCode(badgeCode == null ? "" : badgeCode.trim());
        row.setPerksJson(perksJson == null || perksJson.isBlank() ? "{}" : perksJson);
        row.setUpdatedAt(OffsetDateTime.now());
        if (existing == null) levelMapper.insert(row); else levelMapper.updateById(row);
        return row;
    }

    @Transactional
    public void deleteLevel(int levelNo) {
        if (levelNo <= 1) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Base level 1 cannot be deleted");
        }
        levelMapper.deleteById(levelNo);
    }

    public List<UserGrowthAccount> leaderboard(int limit) {
        if (!configService.getBoolean("growth.leaderboard.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Growth leaderboard is disabled");
        }
        int safe = Math.max(1, Math.min(100, limit));
        return accountMapper.selectList(new LambdaQueryWrapper<UserGrowthAccount>()
                .orderByDesc(UserGrowthAccount::getTotalXp)
                .last("LIMIT " + safe));
    }

    private GrowthLevelConfig resolveLevel(long totalXp) {
        List<GrowthLevelConfig> levels = listLevels();
        GrowthLevelConfig best = new GrowthLevelConfig();
        best.setLevelNo(1);
        best.setTitle("Lv.1");
        best.setMinXp(0L);
        for (GrowthLevelConfig lv : levels) {
            if (lv.getMinXp() != null && totalXp >= lv.getMinXp()) {
                best = lv;
            }
        }
        return best;
    }

    private void assertEnabled() {
        if (!configService.getBoolean("growth.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Growth and points system is currently disabled");
        }
    }
}
