package com.fuzstar.backend.social.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.service.NotificationPreferenceService;
import com.fuzstar.backend.social.mapper.NotificationMapper;
import com.fuzstar.backend.social.model.Notification;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Service
public class NotificationService {

    private final NotificationMapper notificationMapper;
    private final JsonMapper jsonMapper;
    @Autowired(required = false)
    private NotificationPreferenceService preferenceService;
    @Autowired(required = false)
    private NotificationSseHub sseHub;
    @Autowired(required = false)
    private com.fuzstar.backend.social.preference.NotificationPreferenceService v39PreferenceService;
    @Autowired(required = false)
    private DynamicConfigService configService;

    public NotificationService(NotificationMapper notificationMapper, JsonMapper jsonMapper) {
        this.notificationMapper = notificationMapper;
        this.jsonMapper = jsonMapper;
    }

    public void notifyUser(Long userId, Long actorId, String type, String targetType, Long targetId, Map<String, Object> payload) {
        if (userId == null || (actorId != null && actorId.equals(userId) && !"PENALTY".equals(type) && !"MODERATION".equals(type))) {
            return;
        }
        if (preferenceService != null && !preferenceService.shouldDeliverInApp(userId, type)) {
            return;
        }
        if (v39PreferenceService != null && !v39PreferenceService.shouldDeliverNow(userId)) {
            return;
        }
        String payloadJson;
        try {
            payloadJson = payload == null || payload.isEmpty() ? "{}" : jsonMapper.writeValueAsString(payload);
        } catch (Exception e) {
            payloadJson = "{}";
        }
        OffsetDateTime now = OffsetDateTime.now();
        String normTargetType = targetType == null ? "" : targetType;
        boolean aggregatable = targetId != null
                && java.util.Set.of("LIKE", "BOOKMARK", "REACTION").contains(type)
                && isAggregationEnabled();
        String groupKey = aggregatable ? (type + ":" + normTargetType + ":" + targetId) : "";
        if (aggregatable) {
            int windowMinutes = getAggregateWindowMinutes();
            Notification existing = notificationMapper.selectOne(new LambdaQueryWrapper<Notification>()
                    .eq(Notification::getUserId, userId)
                    .eq(Notification::getGroupKey, groupKey)
                    .eq(Notification::getIsRead, false)
                    .ge(Notification::getUpdatedAt, now.minusMinutes(windowMinutes))
                    .orderByDesc(Notification::getUpdatedAt)
                    .last("LIMIT 1"));
            if (existing != null) {
                existing.setActorId(actorId);
                existing.setPayload(payloadJson);
                existing.setAggregateCount((existing.getAggregateCount() == null ? 1 : existing.getAggregateCount()) + 1);
                existing.setUpdatedAt(now);
                notificationMapper.updateById(existing);
                if (sseHub != null) {
                    sseHub.push(userId, existing);
                }
                return;
            }
        }
        Notification n = new Notification();
        n.setUserId(userId);
        n.setActorId(actorId);
        n.setType(type);
        n.setTargetType(normTargetType);
        n.setTargetId(targetId);
        n.setPayload(payloadJson);
        n.setIsRead(false);
        n.setGroupKey(groupKey);
        n.setAggregateCount(1);
        n.setCreatedAt(now);
        n.setUpdatedAt(now);
        notificationMapper.insert(n);
        if (sseHub != null) {
            sseHub.push(userId, n);
        }
    }

    private boolean isAggregationEnabled() {
        if (configService == null) return false;
        try {
            return configService.getBoolean("notification.aggregate.enabled");
        } catch (Exception e) {
            return false;
        }
    }

    private int getAggregateWindowMinutes() {
        if (configService == null) return 60;
        try {
            return Math.max(1, configService.getInt("notification.aggregate.window_minutes"));
        } catch (Exception e) {
            return 60;
        }
    }

    public List<Notification> listForUser(Long userId, boolean unreadOnly, int limit) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        return notificationMapper.selectList(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(unreadOnly, Notification::getIsRead, false)
                .orderByDesc(Notification::getCreatedAt)
                .last("LIMIT " + safeLimit));
    }

    public long unreadCount(Long userId) {
        return notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, false));
    }

    public void markRead(Long notificationId, Long userId) {
        Notification n = notificationMapper.selectById(notificationId);
        if (n == null || !n.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Notification not found");
        }
        n.setIsRead(true);
        notificationMapper.updateById(n);
    }

    public int markAllRead(Long userId) {
        return notificationMapper.markAllRead(userId);
    }
}
