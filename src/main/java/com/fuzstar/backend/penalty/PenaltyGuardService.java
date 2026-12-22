package com.fuzstar.backend.penalty;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.AuthStateCache;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.penalty.mapper.UserPenaltyMapper;
import com.fuzstar.backend.penalty.model.UserPenalty;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

@Service
public class PenaltyGuardService {

    private final UserPenaltyMapper penaltyMapper;
    private final AuthStateCache authStateCache;

    public PenaltyGuardService(UserPenaltyMapper penaltyMapper, AuthStateCache authStateCache) {
        this.penaltyMapper = penaltyMapper;
        this.authStateCache = authStateCache;
    }

    /**
     * Read-only hot path: active rows are cached per user for 10s (evicted on every
     * penalty mutation). Expired rows are filtered without issuing DB writes per request;
     * the scheduled job persists EXPIRED status in the background.
     */
    public List<UserPenalty> listActive(Long userId) {
        OffsetDateTime now = OffsetDateTime.now();
        List<UserPenalty> rows = authStateCache.getPenalties(userId, () -> penaltyMapper.selectList(
                new LambdaQueryWrapper<UserPenalty>()
                        .eq(UserPenalty::getUserId, userId)
                        .eq(UserPenalty::getStatus, "ACTIVE")));
        return rows.stream()
                .filter(p -> p.getExpiresAt() == null || p.getExpiresAt().isAfter(now))
                .toList();
    }

    public boolean isBanned(Long userId) {
        return listActive(userId).stream().anyMatch(p -> "BAN".equals(p.getPenaltyType()));
    }

    public void assertNotMuted(Long userId) {
        boolean muted = listActive(userId).stream().anyMatch(p -> "MUTE".equals(p.getPenaltyType()));
        if (muted) {
            throw new BusinessException(ErrorCode.ACCOUNT_MUTED);
        }
    }

    public void assertFeatureAllowed(Long userId, String featureCode) {
        boolean restricted = listActive(userId).stream()
                .filter(p -> "FEATURE_RESTRICTION".equals(p.getPenaltyType()))
                .anyMatch(p -> p.getRestrictedFeatures() != null && p.getRestrictedFeatures().contains(featureCode));
        if (restricted) {
            throw new BusinessException(ErrorCode.FEATURE_RESTRICTED,
                    "Feature restricted by penalty: " + featureCode);
        }
    }
}
