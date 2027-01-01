package com.fuzstar.backend.moderation.collab;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.moderation.collab.mapper.ModerationActionTemplateMapper;
import com.fuzstar.backend.moderation.collab.mapper.ModerationTicketNoteMapper;
import com.fuzstar.backend.moderation.collab.model.ModerationActionTemplate;
import com.fuzstar.backend.moderation.collab.model.ModerationTicketNote;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pillar 6: Internal staff notes on moderation tickets & reusable standardized response templates.
 */
@Service
public class ModerationCollaborationService {

    private final ModerationTicketNoteMapper noteMapper;
    private final ModerationActionTemplateMapper templateMapper;

    public ModerationCollaborationService(ModerationTicketNoteMapper noteMapper,
                                          ModerationActionTemplateMapper templateMapper) {
        this.noteMapper = noteMapper;
        this.templateMapper = templateMapper;
    }

    @Transactional
    public Map<String, Object> addInternalNote(Long authorId, Long taskId, String note) {
        if (note == null || note.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Internal note must not be blank");
        }
        String trimmed = note.trim();
        long id = IdWorker.getId();
        ModerationTicketNote entity = new ModerationTicketNote();
        entity.setId(id);
        entity.setTaskId(taskId);
        entity.setAuthorId(authorId);
        entity.setNote(trimmed);
        entity.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        noteMapper.insert(entity);
        return Map.of("id", id, "taskId", taskId, "authorId", authorId, "note", trimmed);
    }

    public List<Map<String, Object>> listInternalNotes(Long taskId) {
        return noteMapper.selectList(new LambdaQueryWrapper<ModerationTicketNote>()
                        .eq(ModerationTicketNote::getTaskId, taskId)
                        .orderByAsc(ModerationTicketNote::getCreatedAt)
                        .last("LIMIT 200"))
                .stream()
                .map(n -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", n.getId());
                    row.put("task_id", n.getTaskId());
                    row.put("author_id", n.getAuthorId());
                    row.put("note", n.getNote());
                    row.put("created_at", n.getCreatedAt());
                    return row;
                })
                .toList();
    }

    public List<Map<String, Object>> listTemplates() {
        return templateMapper.selectList(new LambdaQueryWrapper<ModerationActionTemplate>()
                        .eq(ModerationActionTemplate::getEnabled, true)
                        .orderByAsc(ModerationActionTemplate::getTemplateCode))
                .stream()
                .map(t -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", t.getId());
                    row.put("template_code", t.getTemplateCode());
                    row.put("title", t.getTitle());
                    row.put("decision", t.getDecision());
                    row.put("user_message", t.getUserMessage());
                    row.put("enabled", t.getEnabled());
                    row.put("updated_at", t.getUpdatedAt());
                    return row;
                })
                .toList();
    }

    @Transactional
    public Map<String, Object> upsertTemplate(String code, String title, String decision, String userMessage, Boolean enabled) {
        String normCode = code.trim().toUpperCase(Locale.ROOT);
        String normDecision = decision.trim().toUpperCase(Locale.ROOT);
        String normTitle = title.trim();
        String normMessage = userMessage.trim();
        boolean isEnabled = enabled == null || enabled;
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        ModerationActionTemplate existing = templateMapper.selectOne(
                new LambdaQueryWrapper<ModerationActionTemplate>()
                        .eq(ModerationActionTemplate::getTemplateCode, normCode));
        if (existing == null) {
            ModerationActionTemplate created = new ModerationActionTemplate();
            created.setId(IdWorker.getId());
            created.setTemplateCode(normCode);
            created.setTitle(normTitle);
            created.setDecision(normDecision);
            created.setUserMessage(normMessage);
            created.setEnabled(isEnabled);
            created.setCreatedAt(now);
            created.setUpdatedAt(now);
            templateMapper.insert(created);
        } else {
            existing.setTitle(normTitle);
            existing.setDecision(normDecision);
            existing.setUserMessage(normMessage);
            existing.setEnabled(isEnabled);
            existing.setUpdatedAt(now);
            templateMapper.updateById(existing);
        }
        return Map.of("templateCode", normCode, "title", normTitle, "decision", normDecision);
    }
}
