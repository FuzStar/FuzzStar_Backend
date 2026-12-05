package com.fuzzstar.backend.module.notify.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fuzzstar.backend.module.notify.entity.NotificationEntity;
import com.fuzzstar.backend.module.notify.mapper.NotificationMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 站内通知。互动动作发生时同步落库，被操作人下次拉取即可见。
 */
@Service
public class NotificationService {

    public static final String TYPE_LIKE = "like";
    public static final String TYPE_COMMENT = "comment";
    public static final String TYPE_REPLY = "reply";
    public static final String TYPE_FOLLOW = "follow";
    public static final String TYPE_SYSTEM = "system";
    public static final String TYPE_REPORT_RESULT = "report_result";
    public static final String TYPE_MENTION = "mention";
    public static final String TYPE_REACTION = "reaction";
    public static final String TYPE_SOLVED = "solved";

    private final NotificationMapper notificationMapper;

    public NotificationService(NotificationMapper notificationMapper) {
        this.notificationMapper = notificationMapper;
    }

    public record NotificationView(long id, String type, String content, String link,
                                   boolean read, String createdAt) {
    }

    public void create(long userId, String type, String content, String link) {
        NotificationEntity n = new NotificationEntity();
        n.setUserId(userId);
        n.setType(type);
        n.setContent(content);
        n.setLink(link);
        n.setIsRead(0);
        n.setCreatedAt(LocalDateTime.now());
        notificationMapper.insert(n);
    }

    public List<NotificationView> list(long userId, boolean onlyUnread, long cursor, int limit) {
        List<NotificationEntity> rows = notificationMapper.selectList(
                new LambdaQueryWrapper<NotificationEntity>()
                        .eq(NotificationEntity::getUserId, userId)
                        .eq(onlyUnread, NotificationEntity::getIsRead, 0)
                        .lt(cursor > 0, NotificationEntity::getId, cursor)
                        .orderByDesc(NotificationEntity::getId)
                        .last("LIMIT " + limit));
        return rows.stream().map(n -> new NotificationView(n.getId(), n.getType(), n.getContent(),
                n.getLink(), n.getIsRead() != null && n.getIsRead() == 1,
                n.getCreatedAt() == null ? null : n.getCreatedAt().toString())).toList();
    }

    public long unreadCount(long userId) {
        return notificationMapper.selectCount(new LambdaQueryWrapper<NotificationEntity>()
                .eq(NotificationEntity::getUserId, userId)
                .eq(NotificationEntity::getIsRead, 0));
    }

    public void markRead(long userId, long id) {
        notificationMapper.update(null, new LambdaUpdateWrapper<NotificationEntity>()
                .eq(NotificationEntity::getId, id)
                .eq(NotificationEntity::getUserId, userId)
                .set(NotificationEntity::getIsRead, 1));
    }

    public void markAllRead(long userId) {
        notificationMapper.update(null, new LambdaUpdateWrapper<NotificationEntity>()
                .eq(NotificationEntity::getUserId, userId)
                .eq(NotificationEntity::getIsRead, 0)
                .set(NotificationEntity::getIsRead, 1));
    }
}
