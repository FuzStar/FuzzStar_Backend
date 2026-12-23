package com.fuzstar.backend.growth;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.growth.mapper.GrowthLevelConfigMapper;
import com.fuzstar.backend.growth.mapper.UserGrowthAccountMapper;
import com.fuzstar.backend.growth.mapper.UserPointLedgerMapper;
import com.fuzstar.backend.growth.model.GrowthLevelConfig;
import com.fuzstar.backend.growth.model.UserGrowthAccount;
import com.fuzstar.backend.growth.model.UserPointLedger;
import com.fuzstar.backend.growth.service.GrowthAndPointsService;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class GrowthAndPointsServiceTest {

    @Test
    void dailyCheckinStreakDailyCapsAndLevelUpShouldFollowDynamicConfig() {
        UserGrowthAccountMapper accMapper = mock(UserGrowthAccountMapper.class);
        UserPointLedgerMapper ledgerMapper = mock(UserPointLedgerMapper.class);
        GrowthLevelConfigMapper lvMapper = mock(GrowthLevelConfigMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);

        when(cfg.getBoolean("growth.enabled")).thenReturn(true);
        when(cfg.getLong("growth.reward.daily_checkin_xp")).thenReturn(20L);
        when(cfg.getLong("growth.reward.daily_checkin_points")).thenReturn(10L);
        when(cfg.getLong("growth.reward.streak_bonus_points")).thenReturn(5L);
        when(cfg.getInt("growth.reward.streak_bonus_interval_days")).thenReturn(7);
        when(cfg.getLong("growth.xp.daily_cap")).thenReturn(25L);
        when(cfg.getLong("growth.points.daily_cap")).thenReturn(100L);

        GrowthLevelConfig lv1 = new GrowthLevelConfig();
        lv1.setLevelNo(1); lv1.setTitle("New Paw"); lv1.setMinXp(0L);
        GrowthLevelConfig lv2 = new GrowthLevelConfig();
        lv2.setLevelNo(2); lv2.setTitle("Curious Kit"); lv2.setMinXp(100L);
        when(lvMapper.selectList(any())).thenReturn(List.of(lv1, lv2));

        UserGrowthAccount acc = new UserGrowthAccount();
        acc.setUserId(1L);
        acc.setTotalXp(90L);
        acc.setPointsBalance(50L);
        acc.setCurrentLevel(1);
        acc.setLevelTitle("New Paw");
        acc.setDailyStreak(6);
        acc.setLastCheckinDate(LocalDate.now(ZoneOffset.UTC).minusDays(1));
        when(accMapper.selectById(1L)).thenReturn(acc);
        when(accMapper.update(any(), any())).thenReturn(1);
        when(ledgerMapper.selectList(any())).thenReturn(List.of());

        GrowthAndPointsService svc = new GrowthAndPointsService(accMapper, ledgerMapper, lvMapper, cfg);
        Map<String, Object> res = svc.dailyCheckin(1L);
        assertThat(res.get("streak")).isEqualTo(7);
        assertThat(res.get("bonusPoints")).isEqualTo(5L);
        assertThat(res.get("awardedPoints")).isEqualTo(15L);
        assertThat(acc.getCurrentLevel()).isEqualTo(2);
        assertThat(acc.getLevelTitle()).isEqualTo("Curious Kit");

        // Duplicate same-day check-in rejected
        assertThatThrownBy(() -> svc.dailyCheckin(1L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.CONFLICT);

        // Daily XP cap enforced (20 already earned, cap 25 -> award 5)
        UserPointLedger earned = new UserPointLedger();
        earned.setXpDelta(20L);
        earned.setPointsDelta(15L);
        when(ledgerMapper.selectList(any())).thenReturn(List.of(earned));
        UserPointLedger capped = svc.awardAction(1L, "ARTWORK_PUBLISHED", 30L, 20L, "ARTWORK", "1", "cap test");
        assertThat(capped.getXpDelta()).isEqualTo(5L);
        assertThat(capped.getPointsDelta()).isEqualTo(20L);
    }
}
