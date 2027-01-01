package com.fuzstar.backend;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cluster.ClusterSyncBus;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.web.GlobalMuteAndMinorInterceptor;
import com.fuzstar.backend.community.mapper.CommunityBadgeMapper;
import com.fuzstar.backend.community.mapper.UserBadgeMapper;
import com.fuzstar.backend.community.model.CommunityBadge;
import com.fuzstar.backend.community.model.UserBadge;
import com.fuzstar.backend.compliance.age.service.MinorProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.creator.mapper.ConventionPhotoClaimMapper;
import com.fuzstar.backend.creator.mapper.CreatorCommissionBoardMapper;
import com.fuzstar.backend.creator.mapper.CreatorQueueSlotMapper;
import com.fuzstar.backend.creator.mapper.UserSocialBindingMapper;
import com.fuzstar.backend.creator.model.ConventionPhotoClaim;
import com.fuzstar.backend.creator.model.CreatorQueueSlot;
import com.fuzstar.backend.creator.service.CommissionBoardService;
import com.fuzstar.backend.creator.service.ConventionPhotoClaimService;
import com.fuzstar.backend.creator.service.ExternalChallengeVerifier;
import com.fuzstar.backend.creator.service.SocialBindingService;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.growth.mapper.GrowthLevelConfigMapper;
import com.fuzstar.backend.growth.mapper.UserGrowthAccountMapper;
import com.fuzstar.backend.growth.mapper.UserPointLedgerMapper;
import com.fuzstar.backend.growth.model.GrowthLevelConfig;
import com.fuzstar.backend.growth.model.UserGrowthAccount;
import com.fuzstar.backend.growth.service.GrowthAndPointsService;
import com.fuzstar.backend.identity.AsyncDataExportService;
import com.fuzstar.backend.identity.mapper.DataExportJobMapper;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.mapper.MediaDirectUploadMapper;
import com.fuzstar.backend.media.model.MediaDirectUpload;
import com.fuzstar.backend.media.pipeline.ImageSanitizerPipeline;
import com.fuzstar.backend.media.pipeline.ShortClipValidator;
import com.fuzstar.backend.media.service.MediaService;
import com.fuzstar.backend.media.storage.S3StorageService;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.penalty.PenaltyGuardService;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.service.NotificationService;
import com.fuzstar.backend.social.service.NotificationSseHub;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class V23ProductionSuiteTest {

    @Test
    void commissionBoardShouldValidateStatusUrlAndSlotOwnership() {
        CreatorCommissionBoardMapper boardMapper = mock(CreatorCommissionBoardMapper.class);
        CreatorQueueSlotMapper slotMapper = mock(CreatorQueueSlotMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("feature.commission_board.enabled")).thenReturn(true);

        CommissionBoardService svc = new CommissionBoardService(boardMapper, slotMapper, cfg);
        assertThatThrownBy(() -> svc.upsertBoard(1L, "INVALID", "hi", "", "", ""))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThatThrownBy(() -> svc.upsertBoard(1L, "OPEN", "hi", "", "http://insecure.example", ""))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        var board = svc.upsertBoard(1L, "OPEN", "Open for badges", "2 weeks", "https://mihuashi.com/1", "SFW only");
        assertThat(board.getStatus()).isEqualTo("OPEN");

        CreatorQueueSlot slot = new CreatorQueueSlot();
        slot.setId(10L);
        slot.setCreatorUserId(1L);
        slot.setStage("QUEUED");
        when(slotMapper.selectById(10L)).thenReturn(slot);

        assertThatThrownBy(() -> svc.updateSlotStage(2L, 10L, "SKETCH", ""))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(svc.updateSlotStage(1L, 10L, "SKETCH", "draft ready").getStage()).isEqualTo("SKETCH");
    }

    @Test
    void photoClaimAndReviewShouldNotifyBothParties() {
        ConventionPhotoClaimMapper claimMapper = mock(ConventionPhotoClaimMapper.class);
        ArtworkMapper artMapper = mock(ArtworkMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        NotificationService notify = mock(NotificationService.class);
        when(cfg.getBoolean("feature.photo_claims.enabled")).thenReturn(true);
        when(claimMapper.selectCount(any())).thenReturn(0L);

        Artwork photo = new Artwork();
        photo.setId(20L);
        photo.setAuthorUserId(5L);
        photo.setVisibility("PUBLIC");
        photo.setPublishStatus("PUBLISHED");
        photo.setModerationStatus("APPROVED");
        when(artMapper.selectById(20L)).thenReturn(photo);

        ConventionPhotoClaimService svc = new ConventionPhotoClaimService(claimMapper, artMapper, cfg);
        ReflectionTestUtils.setField(svc, "notificationService", notify);

        ConventionPhotoClaim claim = svc.claimPhoto(9L, 20L, 1L, 2L, 3L, "Hall A");
        claim.setId(30L);
        when(claimMapper.selectById(30L)).thenReturn(claim);
        verify(notify).notifyUser(eq(5L), eq(9L), eq("PHOTO_CLAIM_REQUESTED"), eq("ARTWORK"), eq(20L), any());

        assertThatThrownBy(() -> svc.reviewClaim(30L, 9L, true))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(svc.reviewClaim(30L, 5L, true).getStatus()).isEqualTo("APPROVED");
        verify(notify).notifyUser(eq(9L), eq(5L), eq("PHOTO_CLAIM_APPROVED"), eq("ARTWORK"), eq(20L), any());
    }

    @Test
    void socialBindingAndExternalVerifierShouldBlockSsrf() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("feature.social_bindings.enabled")).thenReturn(true);
        when(cfg.getBoolean("verification.auto_verify.enabled")).thenReturn(true);

        SocialBindingService bindingService = new SocialBindingService(mock(UserSocialBindingMapper.class), cfg);
        assertThat(bindingService.bind(1L, "bilibili", "12345", "https://space.bilibili.com/12345", "Fox").getProvider())
                .isEqualTo("BILIBILI");
        assertThatThrownBy(() -> bindingService.bind(1L, "UNKNOWN", "1", "https://example.com", ""))
                .isInstanceOf(BusinessException.class);

        ExternalChallengeVerifier verifier = new ExternalChallengeVerifier(cfg);
        assertThatThrownBy(() -> verifier.verifyCodeOnProfile("https://127.0.0.1/profile", "FS-VERIFY-123"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void globalMuteAndMinorInterceptorShouldEnforceAndExemptSelfService() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        PenaltyGuardService penalty = mock(PenaltyGuardService.class);
        MinorProtectionService minor = mock(MinorProtectionService.class);
        when(cfg.getBoolean("feature.global_mute_guard.enabled")).thenReturn(true);
        when(cfg.getBoolean("compliance.minor.enforce_interceptor")).thenReturn(true);

        GlobalMuteAndMinorInterceptor interceptor = new GlobalMuteAndMinorInterceptor(
                cfg, new com.fuzstar.backend.common.time.AppTimeService(cfg));
        ReflectionTestUtils.setField(interceptor, "penaltyGuardService", penalty);
        ReflectionTestUtils.setField(interceptor, "minorProtectionService", minor);

        AuthPrincipal principal = new AuthPrincipal(7L, "fox", "USER", 1, "jti");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
        try {
            doThrow(new BusinessException(ErrorCode.ACCOUNT_MUTED)).when(penalty).assertNotMuted(7L);
            MockHttpServletRequest post = new MockHttpServletRequest("POST", "/api/v1/creators/photo-claims");
            assertThatThrownBy(() -> interceptor.preHandle(post, new MockHttpServletResponse(), new Object()))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.ACCOUNT_MUTED);

            MockHttpServletRequest appeal = new MockHttpServletRequest("POST", "/api/v1/penalties/1/appeals");
            assertThat(interceptor.preHandle(appeal, new MockHttpServletResponse(), new Object())).isTrue();

            doNothing().when(penalty).assertNotMuted(7L);
            when(minor.isCurfewActive(eq(7L), any())).thenReturn(true);
            MockHttpServletRequest getReq = new MockHttpServletRequest("GET", "/api/v1/artworks/feed");
            assertThatThrownBy(() -> interceptor.preHandle(getReq, new MockHttpServletResponse(), new Object()))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.AGE_RESTRICTED);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void clusterSyncBusShouldReloadSensitiveWordsAndDispatchSse() {
        ClusterSyncBus bus = new ClusterSyncBus(mock(DynamicConfigService.class), JsonMapper.builder().build());
        SensitiveWordSafetyAdapter safety = mock(SensitiveWordSafetyAdapter.class);
        NotificationSseHub hub = mock(NotificationSseHub.class);
        ReflectionTestUtils.setField(bus, "safetyAdapter", safety);
        ReflectionTestUtils.setField(bus, "sseHub", hub);

        bus.onMessage("{\"type\":\"SENSITIVE_WORDS_RELOAD\"}");
        verify(safety).reloadCustomWords();

        bus.onMessage("{\"type\":\"SSE_NOTIFY\",\"userId\":42,\"notification\":{\"id\":1,\"userId\":42,\"type\":\"COMMENT\"}}");
        verify(hub).pushLocal(eq(42L), any());
    }

    @Test
    void growthLevelUpShouldAutoGrantConfiguredCommunityBadge() {
        UserGrowthAccountMapper accMapper = mock(UserGrowthAccountMapper.class);
        UserPointLedgerMapper ledgerMapper = mock(UserPointLedgerMapper.class);
        GrowthLevelConfigMapper lvMapper = mock(GrowthLevelConfigMapper.class);
        CommunityBadgeMapper badgeMapper = mock(CommunityBadgeMapper.class);
        UserBadgeMapper userBadgeMapper = mock(UserBadgeMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);

        when(cfg.getBoolean("growth.enabled")).thenReturn(true);
        when(cfg.getLong("growth.xp.daily_cap")).thenReturn(500L);
        when(cfg.getLong("growth.points.daily_cap")).thenReturn(500L);
        when(ledgerMapper.selectList(any())).thenReturn(List.of());

        GrowthLevelConfig lv2 = new GrowthLevelConfig();
        lv2.setLevelNo(2); lv2.setTitle("Star Fox"); lv2.setMinXp(100L); lv2.setBadgeCode("STAR_LV2");
        when(lvMapper.selectList(any())).thenReturn(List.of(lv2));

        UserGrowthAccount acc = new UserGrowthAccount();
        acc.setUserId(1L); acc.setTotalXp(90L); acc.setPointsBalance(0L);
        when(accMapper.selectById(1L)).thenReturn(acc);

        CommunityBadge badge = new CommunityBadge();
        badge.setId(77L); badge.setCode("STAR_LV2");
        when(badgeMapper.selectOne(any())).thenReturn(badge);
        when(userBadgeMapper.selectCount(any())).thenReturn(0L);

        GrowthAndPointsService svc = new GrowthAndPointsService(accMapper, ledgerMapper, lvMapper, cfg);
        ReflectionTestUtils.setField(svc, "communityBadgeMapper", badgeMapper);
        ReflectionTestUtils.setField(svc, "userBadgeMapper", userBadgeMapper);

        svc.awardAction(1L, "TEST", 20L, 10L, "TEST", "1", "level up");
        verify(userBadgeMapper).insert(any(UserBadge.class));
    }

    @Test
    void asyncDataExportShouldBuildZipAndUploadToS3() {
        DataExportJobMapper jobMapper = mock(DataExportJobMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        S3StorageService s3 = mock(S3StorageService.class);
        when(cfg.getInt("export.async.ttl_hours")).thenReturn(24);
        doAnswer(inv -> {
            com.fuzstar.backend.identity.model.DataExportJob j = inv.getArgument(0);
            j.setId(101L);
            return 1;
        }).when(jobMapper).insert(any(com.fuzstar.backend.identity.model.DataExportJob.class));

        AsyncDataExportService svc = new AsyncDataExportService(jobMapper, cfg, JsonMapper.builder().build());
        ReflectionTestUtils.setField(svc, "storageService", s3);

        var job = svc.createZipExport(1L, Map.of("username", "fox"));
        assertThat(job.getStatus()).isEqualTo("READY");
        assertThat(job.getSizeBytes()).isGreaterThan(0L);
        verify(s3).putObject(contains("export-101.zip"), any(byte[].class), eq("application/zip"));
    }

    @Test
    void mediaDirectUploadAndShortClipShouldWork() {
        S3StorageService s3 = mock(S3StorageService.class);
        MediaAssetMapper assetMapper = mock(MediaAssetMapper.class);
        MediaDirectUploadMapper directMapper = mock(MediaDirectUploadMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(s3.getBucket()).thenReturn("fuzzstar-media");
        when(s3.presignPut(anyString(), anyString(), anyInt())).thenReturn("https://s3.example/put");
        when(cfg.getBoolean("media.direct_upload.enabled")).thenReturn(true);
        when(cfg.getLong("media.direct_upload.max_bytes")).thenReturn(10_000_000L);
        when(cfg.getInt("media.direct_upload.presign_ttl_seconds")).thenReturn(300);
        when(cfg.getBoolean("media.clip.enabled")).thenReturn(true);
        when(cfg.getLong("media.clip.max_size_bytes")).thenReturn(10_000_000L);
        when(cfg.getInt("media.clip.max_duration_seconds")).thenReturn(30);
        when(cfg.getString("moderation.mode")).thenReturn("POST_THEN_REVIEW");

        MediaService svc = new MediaService(mock(ImageSanitizerPipeline.class), s3, assetMapper, cfg, mock(AbacPolicyEngine.class));
        ReflectionTestUtils.setField(svc, "directUploadMapper", directMapper);
        ReflectionTestUtils.setField(svc, "shortClipValidator", new ShortClipValidator(cfg));

        doAnswer(inv -> {
            MediaDirectUpload s = inv.getArgument(0);
            s.setId(55L);
            return 1;
        }).when(directMapper).insert(any(MediaDirectUpload.class));

        Map<String, Object> presigned = svc.presignDirectUpload(1L, "image/png", 1024, "IMAGE");
        assertThat(presigned.get("putUrl")).isEqualTo("https://s3.example/put");

        MediaDirectUpload issued = new MediaDirectUpload();
        issued.setId(55L); issued.setOwnerUserId(1L); issued.setObjectKey("direct/1/abc.png");
        issued.setMimeType("image/png"); issued.setExpectedSizeBytes(1024L);
        issued.setStatus("ISSUED"); issued.setExpiresAt(OffsetDateTime.now().plusMinutes(5));
        when(directMapper.selectById(55L)).thenReturn(issued);

        assertThat(svc.completeDirectUpload(1L, 55L).getModerationStatus()).isEqualTo("PENDING");

        byte[] gifBytes = new byte[]{'G', 'I', 'F', '8', '9', 'a', 0, 0, 0, 0, 0, 0};
        MockMultipartFile clip = new MockMultipartFile("file", "wave.gif", "image/gif", gifBytes);
        assertThat(svc.uploadShortClip(1L, clip, 5).getMimeType()).isEqualTo("image/gif");
    }
}
