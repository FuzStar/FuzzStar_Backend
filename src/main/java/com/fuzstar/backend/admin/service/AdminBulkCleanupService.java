package com.fuzstar.backend.admin.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Admin "nuke / bulk-cleanup" console for spam/bot accounts:
 * supports dry-run preview and transactional soft-removal of recent artworks, forum posts, comments, and chat messages.
 */
@Service
public class AdminBulkCleanupService {

    private final JdbcTemplate jdbcTemplate;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    public AdminBulkCleanupService(JdbcTemplate jdbcTemplate,
                                   DynamicConfigService configService,
                                   AuditLogService auditLogService) {
        this.jdbcTemplate = jdbcTemplate;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public Map<String, Object> purgeRecentByUser(Long actorId, Long targetUserId, int hours, boolean dryRun, String reason) {
        int maxHours = Math.max(1, configService.getInt("ops.bulk_purge.max_hours", 168));
        if (hours < 1 || hours > maxHours) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "hours must be between 1 and " + maxHours);
        }
        OffsetDateTime since = OffsetDateTime.now().minusHours(hours);

        int artworks;
        int comments;
        int forumPosts;
        int chatMessages;

        if (dryRun) {
            artworks = count("SELECT COUNT(*) FROM artworks WHERE author_user_id = ? AND deleted_at IS NULL AND created_at >= ?", targetUserId, since);
            comments = count("SELECT COUNT(*) FROM comments WHERE author_user_id = ? AND deleted_at IS NULL AND created_at >= ?", targetUserId, since);
            forumPosts = count("SELECT COUNT(*) FROM forum_posts WHERE author_user_id = ? AND deleted_at IS NULL AND created_at >= ?", targetUserId, since);
            chatMessages = count("SELECT COUNT(*) FROM chat_messages WHERE sender_id = ? AND status = 'VISIBLE' AND created_at >= ?", targetUserId, since);
        } else {
            OffsetDateTime now = OffsetDateTime.now();
            artworks = jdbcTemplate.update(
                    "UPDATE artworks SET deleted_at = ?, updated_at = ? WHERE author_user_id = ? AND deleted_at IS NULL AND created_at >= ?",
                    now, now, targetUserId, since);
            comments = jdbcTemplate.update(
                    "UPDATE comments SET deleted_at = ? WHERE author_user_id = ? AND deleted_at IS NULL AND created_at >= ?",
                    now, targetUserId, since);
            forumPosts = jdbcTemplate.update(
                    "UPDATE forum_posts SET deleted_at = ?, updated_at = ? WHERE author_user_id = ? AND deleted_at IS NULL AND created_at >= ?",
                    now, now, targetUserId, since);
            chatMessages = jdbcTemplate.update(
                    "UPDATE chat_messages SET status = 'DELETED' WHERE sender_id = ? AND status = 'VISIBLE' AND created_at >= ?",
                    targetUserId, since);

            if (auditLogService != null) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("hours", hours);
                details.put("reason", reason == null ? "" : reason.trim());
                details.put("artworks", artworks);
                details.put("comments", comments);
                details.put("forumPosts", forumPosts);
                details.put("chatMessages", chatMessages);
                auditLogService.record(actorId, "ADMIN_BULK_PURGE_RECENT", "USER", targetUserId, details);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("targetUserId", targetUserId);
        result.put("hours", hours);
        result.put("dryRun", dryRun);
        result.put("artworksAffected", artworks);
        result.put("commentsAffected", comments);
        result.put("forumPostsAffected", forumPosts);
        result.put("chatMessagesAffected", chatMessages);
        return result;
    }

    private int count(String sql, Long userId, OffsetDateTime since) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class, userId, since);
        return n == null ? 0 : n;
    }
}
