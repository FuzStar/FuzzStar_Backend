package com.fuzstar.backend.social.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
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
        Notification n = new Notification();
        n.setUserId(userId);
        n.setActorId(actorId);
        n.setType(type);
        n.setTargetType(targetType == null ? "" : targetType);
        n.setTargetId(targetId);
        try {
            n.setPayload(payload == null || payload.isEmpty() ? "{}" : jsonMapper.writeValueAsString(payload));
        } catch (Exception e) {
            n.setPayload("{}");
        }
        n.setIsRead(false);
        n.setCreatedAt(OffsetDateTime.now());
        notificationMapper.insert(n);
        if (sseHub != null) {
            sseHub.push(userId, n);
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
