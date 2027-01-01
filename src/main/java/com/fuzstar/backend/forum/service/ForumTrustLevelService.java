package com.fuzstar.backend.forum.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.forum.mapper.ForumUserTrustLevelMapper;
import com.fuzstar.backend.forum.model.ForumUserTrustLevel;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.penalty.PenaltyGuardService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Discourse-inspired configurable Trust Level engine (TL0-TL4).
 */
@Service
public class ForumTrustLevelService {

    private final ForumUserTrustLevelMapper trustMapper;
    private final DynamicConfigService configService;
    private final PenaltyGuardService penaltyGuard;
    private final AuditLogService auditLogService;

    public ForumTrustLevelService(ForumUserTrustLevelMapper trustMapper,
                                  DynamicConfigService configService,
                                  PenaltyGuardService penaltyGuard,
                                  AuditLogService auditLogService) {
        this.trustMapper = trustMapper;
        this.configService = configService;
        this.penaltyGuard = penaltyGuard;
        this.auditLogService = auditLogService;
    }

    public ForumUserTrustLevel getOrCreate(Long userId) {
        ForumUserTrustLevel row = trustMapper.selectById(userId);
        if (row != null) {
            return row;
        }
        OffsetDateTime now = OffsetDateTime.now();
        row = new ForumUserTrustLevel();
        row.setUserId(userId);
        row.setTrustLevel(0);
        row.setTopicsEntered(0);
        row.setPostsRead(0);
        row.setLikesReceived(0);
        row.setPostsCreated(0);
        row.setManualLocked(false);
        row.setComputedAt(now);
        row.setUpdatedAt(now);
        trustMapper.insert(row);
        return row;
    }

    public int getOrComputeTrustLevel(Long userId) {
        if (userId == null) {
            return 0;
        }
        if (penaltyGuard != null && penaltyGuard.isBanned(userId)) {
            return 0;
        }
        if (penaltyGuard != null && penaltyGuard.listActive(userId).stream()
                .anyMatch(p -> "MUTE".equals(p.getPenaltyType()))) {
            return 0;
        }
        ForumUserTrustLevel row = getOrCreate(userId);
        if (Boolean.TRUE.equals(row.getManualLocked())) {
            return row.getTrustLevel() == null ? 0 : row.getTrustLevel();
        }
        int computed = computeLevel(row);
        if (row.getTrustLevel() == null || row.getTrustLevel() != computed) {
            row.setTrustLevel(computed);
            row.setComputedAt(OffsetDateTime.now());
            row.setUpdatedAt(OffsetDateTime.now());
            trustMapper.updateById(row);
        }
        return computed;
    }

    @Transactional
    public void recordActivity(Long userId, int topicsEnteredDelta, int postsReadDelta,
                               int postsCreatedDelta, int likesReceivedDelta) {
        if (userId == null) {
            return;
        }
        ForumUserTrustLevel row = getOrCreate(userId);
        row.setTopicsEntered(Math.max(0, safeInt(row.getTopicsEntered()) + topicsEnteredDelta));
        row.setPostsRead(Math.max(0, safeInt(row.getPostsRead()) + postsReadDelta));
        row.setPostsCreated(Math.max(0, safeInt(row.getPostsCreated()) + postsCreatedDelta));
        row.setLikesReceived(Math.max(0, safeInt(row.getLikesReceived()) + likesReceivedDelta));
        if (!Boolean.TRUE.equals(row.getManualLocked())) {
            row.setTrustLevel(computeLevel(row));
            row.setComputedAt(OffsetDateTime.now());
        }
        row.setUpdatedAt(OffsetDateTime.now());
        trustMapper.updateById(row);
    }

    @Transactional
    public ForumUserTrustLevel adminSetTrustLevel(Long userId, int trustLevel, boolean locked, Long operatorId) {
        if (trustLevel < 0 || trustLevel > 4) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "trustLevel must be between 0 and 4");
        }
        ForumUserTrustLevel row = getOrCreate(userId);
        row.setTrustLevel(trustLevel);
        row.setManualLocked(locked);
        row.setComputedAt(OffsetDateTime.now());
        row.setUpdatedAt(OffsetDateTime.now());
        trustMapper.updateById(row);
        if (auditLogService != null) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("trustLevel", trustLevel);
            detail.put("manualLocked", locked);
            auditLogService.record(operatorId, "FORUM_TRUST_LEVEL_SET", "USER", userId, detail, null);
        }
        return row;
    }

    public void assertTrustLevel(Long userId, int requiredLevel, String action) {
        if (requiredLevel <= 0) {
            return;
        }
        int actual = getOrComputeTrustLevel(userId);
        if (actual < requiredLevel) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "Trust level TL" + requiredLevel + " required for " + action + " (current: TL" + actual + ")");
        }
    }

    private int computeLevel(ForumUserTrustLevel row) {
        int postsRead = safeInt(row.getPostsRead());
        int postsCreated = safeInt(row.getPostsCreated());
        int likesReceived = safeInt(row.getLikesReceived());

        int tl3Read = configService.getInt("forum.trust.tl3_min_posts_read");
        int tl3Likes = configService.getInt("forum.trust.tl3_min_likes_received");
        if (postsRead >= tl3Read && likesReceived >= tl3Likes) {
            return 3;
        }
        int tl2Read = configService.getInt("forum.trust.tl2_min_posts_read");
        int tl2Likes = configService.getInt("forum.trust.tl2_min_likes_received");
        if (postsRead >= tl2Read && likesReceived >= tl2Likes) {
            return 2;
        }
        int tl1Read = configService.getInt("forum.trust.tl1_min_posts_read");
        int tl1Posts = configService.getInt("forum.trust.tl1_min_posts_created");
        if (postsRead >= tl1Read && postsCreated >= tl1Posts) {
            return 1;
        }
        return 0;
    }

    private static int safeInt(Integer v) {
        return v == null ? 0 : v;
    }
}
