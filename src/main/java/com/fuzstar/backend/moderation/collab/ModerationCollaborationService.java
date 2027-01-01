package com.fuzstar.backend.moderation.collab;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pillar 6: Internal staff notes on moderation tickets & reusable standardized response templates.
 */
@Service
public class ModerationCollaborationService {

    private final JdbcTemplate jdbcTemplate;

    public ModerationCollaborationService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public Map<String, Object> addInternalNote(Long authorId, Long taskId, String note) {
        if (note == null || note.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Internal note must not be blank");
        }
        long id = IdWorker.getId();
        jdbcTemplate.update(
                "INSERT INTO moderation_ticket_notes (id, task_id, author_id, note, created_at) VALUES (?, ?, ?, ?, NOW())",
                id, taskId, authorId, note.trim());
        return Map.of("id", id, "taskId", taskId, "authorId", authorId, "note", note.trim());
    }

    public List<Map<String, Object>> listInternalNotes(Long taskId) {
        return jdbcTemplate.queryForList(
                "SELECT id, task_id, author_id, note, created_at FROM moderation_ticket_notes WHERE task_id = ? ORDER BY created_at ASC LIMIT 200",
                taskId);
    }

    public List<Map<String, Object>> listTemplates() {
        return jdbcTemplate.queryForList(
                "SELECT id, template_code, title, decision, user_message, enabled, updated_at FROM moderation_action_templates WHERE enabled = TRUE ORDER BY template_code ASC");
    }

    @Transactional
    public Map<String, Object> upsertTemplate(String code, String title, String decision, String userMessage, Boolean enabled) {
        String normCode = code.trim().toUpperCase(Locale.ROOT);
        String normDecision = decision.trim().toUpperCase(Locale.ROOT);
        long id = IdWorker.getId();
        jdbcTemplate.update("""
                INSERT INTO moderation_action_templates (id, template_code, title, decision, user_message, enabled, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, NOW(), NOW())
                ON CONFLICT (template_code) DO UPDATE SET
                    title = EXCLUDED.title, decision = EXCLUDED.decision,
                    user_message = EXCLUDED.user_message, enabled = EXCLUDED.enabled, updated_at = NOW()
                """, id, normCode, title.trim(), normDecision, userMessage.trim(), enabled == null || enabled);
        return Map.of("templateCode", normCode, "title", title.trim(), "decision", normDecision);
    }
}
