package com.fuzstar.backend.features;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.convention.mapper.ConventionCheckinMapper;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursonaRevisionMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.identity.DataExportController;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.sms.DisabledSmsGateway;
import com.fuzstar.backend.identity.sms.PhoneVerificationController;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.pipeline.ImageSanitizerPipeline;
import com.fuzstar.backend.media.service.MediaService;
import com.fuzstar.backend.media.storage.S3StorageService;
import com.fuzstar.backend.moderation.service.ImageSafetyRouter;
import com.fuzstar.backend.moderation.service.LocalImageSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuotaExportAndComplianceSpiTest {

    @Test
    void mediaServiceShouldRejectWhenDailyQuotaReached() {
        MediaAssetMapper repo = mock(MediaAssetMapper.class);
        when(repo.countUploadedSince(any(), any())).thenReturn(50L);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getLong("media.quota.daily_upload_limit")).thenReturn(50L);

        MediaService service = new MediaService(
                mock(ImageSanitizerPipeline.class),
                mock(S3StorageService.class),
                repo, cfg, mock(AbacPolicyEngine.class));

        MockMultipartFile file = new MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[]{1, 2, 3});
        assertThatThrownBy(() -> service.uploadImage(1L, file, true, "test"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RATE_LIMITED);
    }

    @Test
    @SuppressWarnings("unchecked")
    void dataExportShouldExcludePasswordAndPhoneHashes() {
        UserMapper userMapper = mock(UserMapper.class);
        User u = new User();
        u.setId(5L);
        u.setUsername("fox");
        u.setEmail("fox@example.com");
        u.setPasswordHash("argon2-secret");
        u.setPhoneHash("sha256-phone");
        when(userMapper.selectById(5L)).thenReturn(u);

        com.fuzstar.backend.identity.service.DataExportService exportService =
                new com.fuzstar.backend.identity.service.DataExportService(
                        userMapper, mock(UserPrivacySettingMapper.class), mock(FursonaMapper.class),
                        mock(FursonaRevisionMapper.class), mock(FursuitMapper.class),
                        mock(ArtworkMapper.class), mock(ConventionCheckinMapper.class));
        DataExportController controller = new DataExportController(exportService);

        Map<String, Object> exported = controller.export(new AuthPrincipal(5L, "fox", "USER", 1, "jti")).data();
        Map<String, Object> profile = (Map<String, Object>) exported.get("profile");
        assertThat(profile).doesNotContainKeys("passwordHash", "phoneHash");
        assertThat(profile.get("username")).isEqualTo("fox");
    }

    @Test
    void complianceSpisShouldRouteCorrectly() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getString("moderation.image_safety.provider")).thenReturn("LOCAL_ONLY");
        ImageSafetyRouter router = new ImageSafetyRouter(cfg, List.of(new LocalImageSafetyAdapter()));
        assertThat(router.activeGateway().providerName()).isEqualTo("LOCAL_ONLY");

        when(cfg.getString("identity.sms.provider")).thenReturn("DISABLED");
        com.fuzstar.backend.identity.sms.PhoneVerificationService phoneService =
                new com.fuzstar.backend.identity.sms.PhoneVerificationService(
                        cfg, List.of(new DisabledSmsGateway()), mock(StringRedisTemplate.class), mock(UserMapper.class));
        PhoneVerificationController phoneCtrl = new PhoneVerificationController(phoneService);
        assertThatThrownBy(() -> phoneCtrl.sendOtp(new PhoneVerificationController.SendPhoneOtpRequest("13800138000"),
                new AuthPrincipal(1L, "fox", "USER", 1, "jti")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FEATURE_DISABLED);
    }
}
