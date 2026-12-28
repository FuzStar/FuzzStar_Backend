package com.fuzstar.backend.social;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.controller.SocialController;
import com.fuzstar.backend.social.mapper.ArtworkInteractionMapper;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import com.fuzstar.backend.social.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SocialAndNotificationTest {

    private ArtworkInteractionMapper interactionMapper;
    private ArtworkMapper artworkMapper;
    private ModerationTaskMapper taskMapper;
    private NotificationService notificationService;
    private DynamicConfigService cfg;
    private SocialController controller;

    @BeforeEach
    void setUp() {
        interactionMapper = mock(ArtworkInteractionMapper.class);
        artworkMapper = mock(ArtworkMapper.class);
        taskMapper = mock(ModerationTaskMapper.class);
        notificationService = mock(NotificationService.class);
        cfg = mock(DynamicConfigService.class);
        when(cfg.getString("moderation.mode")).thenReturn("POST_THEN_REVIEW");

        SensitiveWordSafetyAdapter safety = mock(SensitiveWordSafetyAdapter.class);
        when(safety.sanitizePlainText(anyString())).thenAnswer(i -> i.getArgument(0));
        when(safety.checkText(anyString())).thenReturn(ContentSafetyGateway.SafetyCheckResult.pass());

        com.fuzstar.backend.social.service.SocialService service =
                new com.fuzstar.backend.social.service.SocialService(
                        mock(UserFollowMapper.class),
                        mock(CommentMapper.class),
                        interactionMapper,
                        artworkMapper,
                        taskMapper,
                        notificationService,
                        mock(AbacPolicyEngine.class),
                        safety,
                        cfg
                );
        controller = new SocialController(service);
    }

    @Test
    void likeShouldIncrementCountAndNotifyAuthor() {
        Artwork a = new Artwork();
        a.setId(5L);
        a.setAuthorUserId(20L);
        a.setVisibility("PUBLIC");
        a.setModerationStatus("APPROVED");
        when(artworkMapper.selectById(5L)).thenReturn(a);
        when(interactionMapper.insertLike(10L, 5L)).thenReturn(1);

        AuthPrincipal viewer = new AuthPrincipal(10L, "fan", "USER", 1, "jti");
        controller.like(5L, viewer);

        verify(interactionMapper).adjustLikeCount(5L, 1);
        verify(notificationService).notifyUser(eq(20L), eq(10L), eq("LIKE"), eq("ARTWORK"), eq(5L), any());
    }

    @Test
    void commentUnderReviewThenPostShouldCreateModerationTask() {
        when(cfg.getString("moderation.mode")).thenReturn("REVIEW_THEN_POST");
        Artwork a = new Artwork();
        a.setId(5L);
        a.setAuthorUserId(20L);
        when(artworkMapper.selectById(5L)).thenReturn(a);

        AuthPrincipal viewer = new AuthPrincipal(10L, "fan", "USER", 1, "jti");
        controller.addComment(5L, new SocialController.CreateCommentRequest("Great art!", null), viewer);

        verify(taskMapper).insert(any(ModerationTask.class));
        verify(interactionMapper, never()).adjustCommentCount(anyLong(), anyInt());
    }
}
