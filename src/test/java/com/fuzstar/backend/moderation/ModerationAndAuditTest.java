package com.fuzstar.backend.moderation;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.moderation.controller.ModerationController;
import com.fuzstar.backend.moderation.mapper.AuditLogMapper;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.moderation.mapper.SensitiveWordMapper;
import com.fuzstar.backend.moderation.model.AuditLog;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.model.SensitiveWord;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.ModerationService;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.service.NotificationService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ModerationAndAuditTest {

    @Test
    void customDbSensitiveWordShouldBlockMatchingContent() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("moderation.sensitive_word.enabled")).thenReturn(true);
        SensitiveWordMapper wordMapper = mock(SensitiveWordMapper.class);

        SensitiveWord sw = new SensitiveWord();
        sw.setWord("代购门票");
        sw.setCategory("TICKET_SPAM");
        sw.setAction("BLOCK");
        sw.setEnabled(true);
        when(wordMapper.selectList(any())).thenReturn(List.of(sw));

        SensitiveWordSafetyAdapter adapter = new SensitiveWordSafetyAdapter(cfg, wordMapper);
        ContentSafetyGateway.SafetyCheckResult res = adapter.checkText("出展会代购门票私聊");
        assertThat(res.decision()).isEqualTo(ContentSafetyGateway.Decision.BLOCK);
        assertThat(res.reason()).contains("TICKET_SPAM");
    }

    @Test
    void reviewModerationTaskShouldApproveArtworkNotifyOwnerAndWriteAuditLog() {
        ModerationTaskMapper taskMapper = mock(ModerationTaskMapper.class);
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        NotificationService notificationService = mock(NotificationService.class);
        AuditLogService auditLogService = mock(AuditLogService.class);

        ModerationTask task = new ModerationTask();
        task.setId(88L);
        task.setTargetType("ARTWORK");
        task.setTargetId(55L);
        task.setStatus("PENDING");
        when(taskMapper.selectById(88L)).thenReturn(task);

        Artwork artwork = new Artwork();
        artwork.setId(55L);
        artwork.setAuthorUserId(22L);
        artwork.setModerationStatus("PENDING");
        when(artworkMapper.selectById(55L)).thenReturn(artwork);

        ModerationService service = new ModerationService(
                mock(ReportMapper.class), taskMapper, mock(SensitiveWordMapper.class),
                mock(SensitiveWordSafetyAdapter.class), auditLogService,
                artworkMapper, mock(CommentMapper.class), mock(MediaAssetMapper.class), notificationService);
        ModerationController controller = new ModerationController(service);

        AuthPrincipal mod = new AuthPrincipal(1L, "mod", "MODERATOR", 1, "jti");
        controller.reviewTask(88L, new ModerationController.ReviewTaskRequest(true, "Looks safe"), mod);

        assertThat(task.getStatus()).isEqualTo("APPROVED");
        assertThat(artwork.getModerationStatus()).isEqualTo("APPROVED");
        verify(artworkMapper).updateById(artwork);
        verify(notificationService).notifyUser(eq(22L), eq(1L), eq("MODERATION"), eq("ARTWORK"), eq(55L), any());
        verify(auditLogService).record(eq(1L), eq("MODERATION_APPROVED"), eq("ARTWORK"), eq(55L), any(), isNull());
    }

    @Test
    void auditLogServiceShouldPersistJsonDetails() {
        AuditLogMapper mapper = mock(AuditLogMapper.class);
        AuditLogService service = new AuditLogService(mapper, JsonMapper.builder().build());
        service.record(1L, "CONFIG_UPDATED", "SYSTEM_CONFIG", "moderation.mode", Map.of("new", "REVIEW_THEN_POST"), "hash");
        verify(mapper).insert(any(AuditLog.class));
    }
}
