package com.fuzstar.backend;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.community.controller.CommunityEngagementController;
import com.fuzstar.backend.community.mapper.AnnouncementAckMapper;
import com.fuzstar.backend.community.mapper.AnnouncementMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkCoauthorMapper;
import com.fuzstar.backend.community.mapper.CommunityBadgeMapper;
import com.fuzstar.backend.community.mapper.UserBadgeMapper;
import com.fuzstar.backend.compliance.copyright.mapper.CopyrightTakedownMapper;
import com.fuzstar.backend.compliance.copyright.model.CopyrightTakedown;
import com.fuzstar.backend.compliance.copyright.service.CopyrightTakedownService;
import com.fuzstar.backend.compliance.report.TransparencyReportController;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.developer.mapper.DeveloperApiKeyMapper;
import com.fuzstar.backend.developer.mapper.DeveloperAppMapper;
import com.fuzstar.backend.developer.model.DeveloperApp;
import com.fuzstar.backend.developer.service.DeveloperPortalService;
import com.fuzstar.backend.engagement.mapper.ArtworkContentWarningMapper;
import com.fuzstar.backend.engagement.mapper.CuratedCollectionItemMapper;
import com.fuzstar.backend.engagement.mapper.CuratedCollectionMapper;
import com.fuzstar.backend.engagement.mapper.GuestbookEntryMapper;
import com.fuzstar.backend.engagement.mapper.SocialCardMapper;
import com.fuzstar.backend.engagement.mapper.UserCwPreferenceMapper;
import com.fuzstar.backend.engagement.model.SocialCard;
import com.fuzstar.backend.engagement.service.CommunityCurationService;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.growth.mapper.ConventionOrganizerClaimMapper;
import com.fuzstar.backend.growth.mapper.ConventionSubmissionMapper;
import com.fuzstar.backend.growth.mapper.CreatorVerificationMapper;
import com.fuzstar.backend.growth.model.ConventionSubmission;
import com.fuzstar.backend.growth.model.CreatorVerification;
import com.fuzstar.backend.growth.service.ConventionCommunityService;
import com.fuzstar.backend.growth.service.CreatorVerificationService;
import com.fuzstar.backend.identity.mapper.UserBlockMapper;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.controller.ModerationController;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.moderation.mapper.SensitiveWordMapper;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.controller.SocialController;
import com.fuzstar.backend.social.mapper.ArtworkInteractionMapper;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import com.fuzstar.backend.social.mapper.UserMutedFilterMapper;
import com.fuzstar.backend.social.model.Comment;
import com.fuzstar.backend.social.model.UserMutedFilter;
import com.fuzstar.backend.social.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class BusinessLoopClosureTest {

    @Test
    void copyrightTakedownShouldHideAndRestoreArtwork() {
        CopyrightTakedownMapper claimMapper = mock(CopyrightTakedownMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        AuditLogService audit = mock(AuditLogService.class);
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);

        CopyrightTakedownService svc = new CopyrightTakedownService(claimMapper, cfg, audit);
        ReflectionTestUtils.setField(svc, "artworkMapper", artworkMapper);

        CopyrightTakedown claim = new CopyrightTakedown();
        claim.setId(1L);
        claim.setTargetType("ARTWORK");
        claim.setTargetId(42L);
        claim.setStatus("PENDING");
        when(claimMapper.selectById(1L)).thenReturn(claim);

        Artwork art = new Artwork();
        art.setId(42L);
        art.setAuthorUserId(7L);
        art.setModerationStatus("APPROVED");
        when(artworkMapper.selectById(42L)).thenReturn(art);

        svc.reviewClaim(1L, 99L, true, "confirmed");
        assertThat(art.getModerationStatus()).isEqualTo("REJECTED");
        verify(artworkMapper).updateById(art);

        claim.setStatus("COUNTER_NOTICE_FILED");
        svc.restoreContent(1L, 99L, "counter accepted");
        assertThat(art.getModerationStatus()).isEqualTo("APPROVED");
        verify(artworkMapper, times(2)).updateById(art);
    }

    @Test
    void createReportShouldAutoCreateModerationTaskForArtwork() {
        ReportMapper reportMapper = mock(ReportMapper.class);
        ModerationTaskMapper taskMapper = mock(ModerationTaskMapper.class);
        when(taskMapper.selectCount(any())).thenReturn(0L);

        com.fuzstar.backend.moderation.service.ModerationService service =
                new com.fuzstar.backend.moderation.service.ModerationService(
                        reportMapper, taskMapper, mock(SensitiveWordMapper.class),
                        mock(SensitiveWordSafetyAdapter.class), mock(AuditLogService.class),
                        mock(ArtworkMapper.class), mock(CommentMapper.class),
                        mock(com.fuzstar.backend.media.mapper.MediaAssetMapper.class),
                        mock(NotificationService.class));
        ModerationController controller = new ModerationController(service);

        AuthPrincipal reporter = new AuthPrincipal(5L, "reporter", "USER", 1, "jti");
        controller.createReport(new ModerationController.CreateReportRequest("ARTWORK", 10L, "ART_THEFT", "stolen"), reporter);

        verify(reportMapper).insert(any(com.fuzstar.backend.moderation.model.Report.class));
        verify(taskMapper).insert(any(ModerationTask.class));
    }

    @Test
    void transparencyReportShouldCacheVerifyChain() {
        AuditLogService audit = mock(AuditLogService.class);
        when(audit.verifyChain()).thenReturn(Map.of("valid", true));

        com.fuzstar.backend.compliance.report.TransparencyReportService service =
                new com.fuzstar.backend.compliance.report.TransparencyReportService(
                        mock(ReportMapper.class),
                        mock(com.fuzstar.backend.moderation.mapper.ContentAppealMapper.class),
                        mock(CopyrightTakedownMapper.class),
                        audit);
        TransparencyReportController controller = new TransparencyReportController(service);

        controller.report();
        controller.report();
        verify(audit, times(1)).verifyChain();
    }

    @Test
    void followingFeedShouldKeepNextCursorWhenPageFullyFiltered() {
        UserFollowMapper followMapper = mock(UserFollowMapper.class);
        UserBlockMapper blockMapper = mock(UserBlockMapper.class);
        UserMutedFilterMapper mutedMapper = mock(UserMutedFilterMapper.class);
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);

        when(followMapper.findFolloweeIds(1L)).thenReturn(List.of(2L));
        when(blockMapper.findBlockedIds(1L)).thenReturn(List.of());

        Artwork a1 = new Artwork();
        a1.setId(100L);
        a1.setAuthorUserId(2L);
        a1.setTitle("muted word here");
        a1.setTags(List.of("spam"));

        Artwork a2 = new Artwork();
        a2.setId(90L);
        a2.setAuthorUserId(2L);
        a2.setTitle("older art");
        a2.setTags(List.of("ok"));

        when(artworkMapper.selectList(any())).thenReturn(List.of(a1, a2));
        UserMutedFilter mf = new UserMutedFilter();
        mf.setFilterType("TAG");
        mf.setFilterValue("spam");
        when(mutedMapper.selectList(any())).thenReturn(List.of(mf));

        com.fuzstar.backend.community.service.CommunityEngagementService service =
                new com.fuzstar.backend.community.service.CommunityEngagementService(
                        artworkMapper, mock(ArtworkCoauthorMapper.class),
                        followMapper, blockMapper, mutedMapper,
                        mock(CommunityBadgeMapper.class), mock(UserBadgeMapper.class),
                        mock(AnnouncementMapper.class), mock(AnnouncementAckMapper.class),
                        mock(NotificationService.class), mock(AbacPolicyEngine.class));
        CommunityEngagementController controller = new CommunityEngagementController(service);

        AuthPrincipal user = new AuthPrincipal(1L, "viewer", "USER", 1, "jti");
        var res = controller.followingFeed(null, 1, user).data();
        assertThat(res.items()).isEmpty();
        assertThat(res.hasMore()).isTrue();
        assertThat(res.nextCursor()).isEqualTo("100");
    }

    @Test
    void addCommentShouldNotifyParentAuthorAndMentionedUser() {
        CommentMapper commentMapper = mock(CommentMapper.class);
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        NotificationService notify = mock(NotificationService.class);
        SensitiveWordSafetyAdapter safety = mock(SensitiveWordSafetyAdapter.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        UserMapper userMapper = mock(UserMapper.class);

        com.fuzstar.backend.social.service.SocialService service =
                new com.fuzstar.backend.social.service.SocialService(
                        mock(UserFollowMapper.class), commentMapper, mock(ArtworkInteractionMapper.class),
                        artworkMapper, mock(ModerationTaskMapper.class), notify,
                        mock(AbacPolicyEngine.class), safety, cfg);
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        SocialController controller = new SocialController(service);

        Artwork art = new Artwork();
        art.setId(10L);
        art.setAuthorUserId(2L);
        art.setVisibility("PUBLIC");
        art.setModerationStatus("APPROVED");
        art.setPublishStatus("PUBLISHED");
        art.setCommentsDisabled(false);
        when(artworkMapper.selectById(10L)).thenReturn(art);

        Comment parent = new Comment();
        parent.setId(50L);
        parent.setArtworkId(10L);
        parent.setAuthorUserId(3L);
        parent.setModerationStatus("APPROVED");
        when(commentMapper.selectById(50L)).thenReturn(parent);

        User alice = new User();
        alice.setId(4L);
        alice.setUsername("alice");
        when(userMapper.findByUsernameActive("alice")).thenReturn(alice);

        when(safety.sanitizePlainText(anyString())).thenAnswer(inv -> inv.getArgument(0));
        when(safety.checkText(anyString())).thenReturn(ContentSafetyGateway.SafetyCheckResult.pass());
        when(cfg.getString("moderation.mode")).thenReturn("POST_THEN_REVIEW");

        doAnswer(inv -> {
            Comment inserted = inv.getArgument(0);
            inserted.setId(99L);
            return 1;
        }).when(commentMapper).insert(any(Comment.class));

        AuthPrincipal actor = new AuthPrincipal(1L, "bob", "USER", 1, "jti");
        controller.addComment(10L, new SocialController.CreateCommentRequest("hi @alice", 50L), actor);

        verify(notify).notifyUser(eq(2L), eq(1L), eq("COMMENT"), eq("ARTWORK"), eq(10L), any());
        verify(notify).notifyUser(eq(3L), eq(1L), eq("COMMENT_REPLY"), eq("ARTWORK"), eq(10L), any());
        verify(notify).notifyUser(eq(4L), eq(1L), eq("MENTION"), eq("ARTWORK"), eq(10L), any());
    }

    @Test
    void developerPortalShouldReturnWebhookSecretOnceAndDeleteOAuthClientOnRevoke() {
        DeveloperAppMapper appMapper = mock(DeveloperAppMapper.class);
        DeveloperApiKeyMapper keyMapper = mock(DeveloperApiKeyMapper.class);
        RegisteredClientRepository clientRepo = mock(RegisteredClientRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        when(cfg.getBoolean("developer.portal.enabled")).thenReturn(true);
        when(cfg.getInt("developer.app.max_per_user")).thenReturn(5);
        when(cfg.getCsvList("developer.allowed_oauth_scopes")).thenReturn(List.of("openid", "profile"));
        when(appMapper.selectCount(any())).thenReturn(0L);
        when(encoder.encode(anyString())).thenReturn("hashed");

        DeveloperPortalService svc = new DeveloperPortalService(
                appMapper, keyMapper, clientRepo, encoder, cfg, mock(AuditLogService.class));
        ReflectionTestUtils.setField(svc, "jdbcTemplate", jdbc);

        Map<String, Object> created = svc.createApp(
                10L, "My App", "desc", "https://app.fuzzstar.test",
                List.of("https://app.fuzzstar.test/cb"), List.of("openid"),
                "PUBLIC_SPA", "https://1.1.1.1/webhook");
        assertThat(created.get("webhookSecretOnce")).isInstanceOf(String.class);
        assertThat(String.valueOf(created.get("webhookSecretOnce"))).isNotBlank();

        DeveloperApp app = (DeveloperApp) created.get("app");
        app.setId(88L);
        when(appMapper.selectById(88L)).thenReturn(app);
        when(keyMapper.selectList(any())).thenReturn(List.of());

        svc.revokeApp(88L, 10L);
        verify(jdbc).update("DELETE FROM oauth2_registered_client WHERE client_id = ?", app.getOauthClientId());
    }

    @Test
    void conventionCorrectionShouldUpdateTargetAndDuplicateSlugShouldConflict() {
        ConventionSubmissionMapper subMapper = mock(ConventionSubmissionMapper.class);
        ConventionMapper conMapper = mock(ConventionMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("growth.enabled")).thenReturn(false);

        ConventionCommunityService svc = new ConventionCommunityService(
                subMapper, mock(ConventionOrganizerClaimMapper.class), conMapper, cfg, mock(AuditLogService.class));

        ConventionSubmission dupSub = new ConventionSubmission();
        dupSub.setId(1L);
        dupSub.setSubmissionType("NEW_CONVENTION");
        dupSub.setSlug("dup-con");
        dupSub.setName("Dup Con");
        dupSub.setStatus("PENDING");
        when(subMapper.selectById(1L)).thenReturn(dupSub);
        when(conMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> svc.reviewSubmission(1L, 9L, true, "dup"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.CONFLICT);

        Convention target = new Convention();
        target.setId(55L);
        target.setName("Old Name");
        target.setCity("Old City");
        ConventionSubmission fix = new ConventionSubmission();
        fix.setId(2L);
        fix.setSubmissionType("CORRECTION");
        fix.setTargetConventionId(55L);
        fix.setName("New Name");
        fix.setCity("Shanghai");
        fix.setVenue("Expo Hall");
        fix.setStartDate(LocalDate.of(2027, 8, 1));
        fix.setEndDate(LocalDate.of(2027, 8, 3));
        fix.setStatus("PENDING");
        when(subMapper.selectById(2L)).thenReturn(fix);
        when(conMapper.selectById(55L)).thenReturn(target);

        svc.reviewSubmission(2L, 9L, true, "fixed");
        assertThat(target.getName()).isEqualTo("New Name");
        assertThat(target.getCity()).isEqualTo("Shanghai");
        assertThat(target.getVenueName()).isEqualTo("Expo Hall");
        verify(conMapper).updateById(target);
    }

    @Test
    void creatorVerificationRevokeShouldRequireApprovedAndNotify() {
        CreatorVerificationMapper mapper = mock(CreatorVerificationMapper.class);
        NotificationService notify = mock(NotificationService.class);
        CreatorVerificationService svc = new CreatorVerificationService(
                mapper, mock(DynamicConfigService.class), mock(AuditLogService.class));
        ReflectionTestUtils.setField(svc, "notificationService", notify);

        CreatorVerification pending = new CreatorVerification();
        pending.setId(1L);
        pending.setUserId(7L);
        pending.setCreatorType("ARTIST");
        pending.setStatus("PENDING_REVIEW");
        when(mapper.selectById(1L)).thenReturn(pending);

        assertThatThrownBy(() -> svc.revoke(1L, 9L, "too early"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.CONFLICT);

        svc.review(1L, 9L, true, "ok");
        verify(notify).notifyUser(eq(7L), eq(9L), eq("CREATOR_VERIFICATION_APPROVED"),
                eq("CREATOR_VERIFICATION"), eq(1L), any());
    }

    @Test
    void socialCardMutualOnlyContactShouldAllowMutualFollowersOnly() {
        SocialCardMapper cardMapper = mock(SocialCardMapper.class);
        UserFollowMapper followMapper = mock(UserFollowMapper.class);
        CommunityCurationService svc = new CommunityCurationService(
                mock(GuestbookEntryMapper.class), mock(CuratedCollectionMapper.class),
                mock(CuratedCollectionItemMapper.class), cardMapper,
                mock(ArtworkContentWarningMapper.class), mock(UserCwPreferenceMapper.class),
                mock(DynamicConfigService.class));
        ReflectionTestUtils.setField(svc, "userFollowMapper", followMapper);

        SocialCard c1 = new SocialCard();
        c1.setUserId(2L);
        c1.setExternalContactHint("qq:123456");
        c1.setMutualOnlyContact(true);
        c1.setExpiresAt(OffsetDateTime.now().plusDays(1));

        SocialCard c2 = new SocialCard();
        c2.setUserId(3L);
        c2.setExternalContactHint("qq:654321");
        c2.setMutualOnlyContact(true);
        c2.setExpiresAt(OffsetDateTime.now().plusDays(1));

        when(cardMapper.selectList(any())).thenReturn(List.of(c1, c2));
        when(followMapper.isFollowing(1L, 2L)).thenReturn(true);
        when(followMapper.isFollowing(2L, 1L)).thenReturn(true);
        when(followMapper.isFollowing(1L, 3L)).thenReturn(true);
        when(followMapper.isFollowing(3L, 1L)).thenReturn(false);

        List<SocialCard> res = svc.listActiveSocialCards(1L);
        assertThat(res.get(0).getExternalContactHint()).isEqualTo("qq:123456");
        assertThat(res.get(1).getExternalContactHint()).isEmpty();
    }
}
