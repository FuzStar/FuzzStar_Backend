package com.fuzstar.backend.platform;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.community.mapper.CommunityBadgeMapper;
import com.fuzstar.backend.community.mapper.UserBadgeMapper;
import com.fuzstar.backend.community.model.CommunityBadge;
import com.fuzstar.backend.community.model.UserBadge;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.growth.model.CreatorVerification;
import com.fuzstar.backend.growth.service.CreatorVerificationService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.media.pipeline.ShortClipValidator;
import com.fuzstar.backend.platform.controller.ProfileAndFormsController;
import com.fuzstar.backend.platform.mapper.FursonaAltFormMapper;
import com.fuzstar.backend.platform.mapper.UserProfileShowcaseMapper;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OpsOEmbedClipAndShowcaseTest {

    @Test
    void shortClipValidatorShouldDetectMagicBytesAndEnforceLimits() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getBoolean("media.clip.enabled")).thenReturn(true);
        when(cfg.getLong("media.clip.max_size_bytes")).thenReturn(10_000_000L);
        when(cfg.getInt("media.clip.max_duration_seconds")).thenReturn(30);

        ShortClipValidator validator = new ShortClipValidator(cfg);
        byte[] gif = new byte[]{'G', 'I', 'F', '8', '9', 'a', 0, 0, 0, 0, 0, 0};
        byte[] mp4 = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};
        byte[] webm = new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] bad = new byte[]{'P', 'K', 3, 4, 0, 0, 0, 0, 0, 0, 0, 0};

        assertThat(validator.validate(gif, 5000, 10)).isEqualTo("image/gif");
        assertThat(validator.validate(mp4, 5000, 15)).isEqualTo("video/mp4");
        assertThat(validator.validate(webm, 5000, 20)).isEqualTo("video/webm");

        assertThatThrownBy(() -> validator.validate(bad, 5000, 10))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.UNSUPPORTED_MEDIA);

        assertThatThrownBy(() -> validator.validate(mp4, 5000, 60))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void showcasePinnedArtworksShouldRequireUniqueOwnedPublicPublishedApproved() {
        FursonaAltFormMapper formMapper = mock(FursonaAltFormMapper.class);
        UserProfileShowcaseMapper showcaseMapper = mock(UserProfileShowcaseMapper.class);
        FursonaMapper fursonaMapper = mock(FursonaMapper.class);
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);

        com.fuzstar.backend.platform.service.ProfileAndFormsService service =
                new com.fuzstar.backend.platform.service.ProfileAndFormsService(formMapper, showcaseMapper, fursonaMapper);
        ReflectionTestUtils.setField(service, "artworkMapper", artworkMapper);
        ProfileAndFormsController controller = new ProfileAndFormsController(service);

        AuthPrincipal user = new AuthPrincipal(10L, "fox", "USER", 1, "test-jti");

        Artwork validArt = new Artwork();
        validArt.setId(1L);
        validArt.setAuthorUserId(10L);
        validArt.setVisibility("PUBLIC");
        validArt.setPublishStatus("PUBLISHED");
        validArt.setModerationStatus("APPROVED");

        Artwork foreignArt = new Artwork();
        foreignArt.setId(2L);
        foreignArt.setAuthorUserId(99L);
        foreignArt.setVisibility("PUBLIC");
        foreignArt.setPublishStatus("PUBLISHED");
        foreignArt.setModerationStatus("APPROVED");

        Artwork privateArt = new Artwork();
        privateArt.setId(3L);
        privateArt.setAuthorUserId(10L);
        privateArt.setVisibility("PRIVATE");
        privateArt.setPublishStatus("PUBLISHED");
        privateArt.setModerationStatus("APPROVED");

        Artwork draftArt = new Artwork();
        draftArt.setId(4L);
        draftArt.setAuthorUserId(10L);
        draftArt.setVisibility("PUBLIC");
        draftArt.setPublishStatus("DRAFT");
        draftArt.setModerationStatus("APPROVED");

        when(artworkMapper.selectById(1L)).thenReturn(validArt);
        when(artworkMapper.selectById(2L)).thenReturn(foreignArt);
        when(artworkMapper.selectById(3L)).thenReturn(privateArt);
        when(artworkMapper.selectById(4L)).thenReturn(draftArt);

        assertThatThrownBy(() -> controller.updateMyShowcase(user,
                new ProfileAndFormsController.ShowcaseRequest(null, List.of(1L, 1L), List.of(), null, "#5B8DEF")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> controller.updateMyShowcase(user,
                new ProfileAndFormsController.ShowcaseRequest(null, List.of(0L), List.of(), null, "#5B8DEF")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        for (Long badId : List.of(2L, 3L, 4L)) {
            assertThatThrownBy(() -> controller.updateMyShowcase(user,
                    new ProfileAndFormsController.ShowcaseRequest(null, List.of(badId), List.of(), null, "#5B8DEF")))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
        }

        var ok = controller.updateMyShowcase(user,
                new ProfileAndFormsController.ShowcaseRequest(null, List.of(1L), List.of("ARTIST"), null, "#5B8DEF"));
        assertThat(ok.data().getPinnedArtworkIds()).containsExactly(1L);
    }

    @Test
    void showcaseShouldValidateOwnedBadgesAndSyncUserProfile() {
        FursonaAltFormMapper formMapper = mock(FursonaAltFormMapper.class);
        UserProfileShowcaseMapper showcaseMapper = mock(UserProfileShowcaseMapper.class);
        FursonaMapper fursonaMapper = mock(FursonaMapper.class);
        UserBadgeMapper userBadgeMapper = mock(UserBadgeMapper.class);
        CommunityBadgeMapper communityBadgeMapper = mock(CommunityBadgeMapper.class);
        CreatorVerificationService creatorVerificationService = mock(CreatorVerificationService.class);
        UserMapper userMapper = mock(UserMapper.class);

        com.fuzstar.backend.platform.service.ProfileAndFormsService service =
                new com.fuzstar.backend.platform.service.ProfileAndFormsService(formMapper, showcaseMapper, fursonaMapper);
        ReflectionTestUtils.setField(service, "userBadgeMapper", userBadgeMapper);
        ReflectionTestUtils.setField(service, "communityBadgeMapper", communityBadgeMapper);
        ReflectionTestUtils.setField(service, "creatorVerificationService", creatorVerificationService);
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ProfileAndFormsController controller = new ProfileAndFormsController(service);

        AuthPrincipal user = new AuthPrincipal(10L, "fox", "USER", 1, "test-jti");

        UserBadge ub = new UserBadge();
        ub.setUserId(10L);
        ub.setBadgeId(100L);
        when(userBadgeMapper.selectList(any())).thenReturn(List.of(ub));

        CommunityBadge cb = new CommunityBadge();
        cb.setId(100L);
        cb.setCode("EARLY_FOX");
        cb.setEnabled(true);
        when(communityBadgeMapper.selectList(any())).thenReturn(List.of(cb));

        CreatorVerification cv = new CreatorVerification();
        cv.setCreatorType("ARTIST");
        cv.setStatus("APPROVED");
        when(creatorVerificationService.listApprovedBadges(10L)).thenReturn(List.of(cv));

        Fursona featured = new Fursona();
        featured.setId(55L);
        featured.setOwnerUserId(10L);
        when(fursonaMapper.selectById(55L)).thenReturn(featured);

        User profile = new User();
        profile.setId(10L);
        when(userMapper.selectById(10L)).thenReturn(profile);

        assertThatThrownBy(() -> controller.updateMyShowcase(user,
                new ProfileAndFormsController.ShowcaseRequest(null, List.of(), List.of("EARLY_FOX", "EARLY_FOX"), null, "#5B8DEF")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> controller.updateMyShowcase(user,
                new ProfileAndFormsController.ShowcaseRequest(null, List.of(), List.of(" "), null, "#5B8DEF")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        assertThatThrownBy(() -> controller.updateMyShowcase(user,
                new ProfileAndFormsController.ShowcaseRequest(null, List.of(), List.of("NOT_OWNED"), null, "#5B8DEF")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);

        var ok = controller.updateMyShowcase(user,
                new ProfileAndFormsController.ShowcaseRequest(55L, List.of(), List.of("EARLY_FOX", "ARTIST"), 77L, "#5B8DEF"));
        assertThat(ok.data().getPinnedBadgeCodes()).containsExactly("EARLY_FOX", "ARTIST");
        assertThat(profile.getPrimaryFursonaId()).isEqualTo(55L);
        assertThat(profile.getBannerMediaId()).isEqualTo(77L);
        verify(userMapper).updateById(profile);
    }
}
