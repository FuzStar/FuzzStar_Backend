package com.fuzstar.backend.moderation;

import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.moderation.controller.ContentAppealController;
import com.fuzstar.backend.moderation.mapper.ContentAppealMapper;
import com.fuzstar.backend.moderation.model.ContentAppeal;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.moderation.service.ContentAppealService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.service.NotificationService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ContentAppealTest {

    @Test
    void approveAppealShouldRestoreArtworkModerationStatus() {
        ContentAppealMapper appealMapper = mock(ContentAppealMapper.class);
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        ContentAppeal appeal = new ContentAppeal();
        appeal.setId(50L);
        appeal.setUserId(10L);
        appeal.setTargetType("ARTWORK");
        appeal.setTargetId(200L);
        appeal.setStatus("PENDING");
        when(appealMapper.selectById(50L)).thenReturn(appeal);

        Artwork artwork = new Artwork();
        artwork.setId(200L);
        artwork.setAuthorUserId(10L);
        artwork.setModerationStatus("REJECTED");
        when(artworkMapper.selectById(200L)).thenReturn(artwork);

        ContentAppealService service = new ContentAppealService(
                appealMapper, artworkMapper, mock(CommentMapper.class),
                mock(NotificationService.class), mock(AuditLogService.class));
        ContentAppealController ctrl = new ContentAppealController(service);
        AuthPrincipal mod = new AuthPrincipal(1L, "mod", "MODERATOR", 1, "jti");

        ctrl.review(50L, new ContentAppealController.ReviewAppealRequest(true, "Verified WIP"), mod);
        assertThat(appeal.getStatus()).isEqualTo("APPROVED");
        assertThat(artwork.getModerationStatus()).isEqualTo("APPROVED");
        verify(artworkMapper).updateById(artwork);
    }
}
