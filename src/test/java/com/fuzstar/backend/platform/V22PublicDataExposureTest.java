package com.fuzstar.backend.platform;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fuzstar.backend.card.ShareCardController;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.community.controller.CommunityEngagementController;
import com.fuzstar.backend.community.model.UserBadge;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.mapper.FursonaImageMapper;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserBlockMapper;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.platform.controller.FacetedSearchController;
import com.fuzstar.backend.platform.controller.OEmbedShareController;
import com.fuzstar.backend.platform.controller.ProfileAndFormsController;
import com.fuzstar.backend.platform.mapper.FursonaAltFormMapper;
import com.fuzstar.backend.platform.mapper.UserProfileShowcaseMapper;
import com.fuzstar.backend.platform.model.UserProfileShowcase;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class V22PublicDataExposureTest {

    private static AbacPolicyEngine abac() {
        return new AbacPolicyEngine(mock(UserBlockMapper.class), mock(UserFollowMapper.class));
    }

    private static User activeUser(Long id) {
        User u = new User();
        u.setId(id);
        u.setUsername("fox");
        u.setNickname("Fox");
        u.setStatus("ACTIVE");
        return u;
    }

    @Test
    void showcaseShouldEnforceProfilePrivacyAndStripInvisiblePins() {
        FursonaAltFormMapper formMapper = mock(FursonaAltFormMapper.class);
        UserProfileShowcaseMapper showcaseMapper = mock(UserProfileShowcaseMapper.class);
        FursonaMapper fursonaMapper = mock(FursonaMapper.class);
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        UserPrivacySettingMapper privacyMapper = mock(UserPrivacySettingMapper.class);
        com.fuzstar.backend.platform.service.ProfileAndFormsService service =
                new com.fuzstar.backend.platform.service.ProfileAndFormsService(formMapper, showcaseMapper, fursonaMapper);
        ReflectionTestUtils.setField(service, "artworkMapper", artworkMapper);
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "privacyMapper", privacyMapper);
        ReflectionTestUtils.setField(service, "abacPolicyEngine", abac());
        ProfileAndFormsController controller = new ProfileAndFormsController(service);

        when(userMapper.selectById(77L)).thenReturn(activeUser(77L));
        UserPrivacySetting privateSetting = new UserPrivacySetting();
        privateSetting.setUserId(77L);
        privateSetting.setProfileVisibility("PRIVATE");
        when(privacyMapper.selectById(77L)).thenReturn(privateSetting);

        assertThatThrownBy(() -> controller.getShowcase(77L, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);

        UserPrivacySetting publicSetting = new UserPrivacySetting();
        publicSetting.setUserId(77L);
        publicSetting.setProfileVisibility("PUBLIC");
        when(privacyMapper.selectById(77L)).thenReturn(publicSetting);

        Artwork publicArt = new Artwork();
        publicArt.setId(1L);
        publicArt.setAuthorUserId(77L);
        publicArt.setVisibility("PUBLIC");
        publicArt.setPublishStatus("PUBLISHED");
        publicArt.setModerationStatus("APPROVED");
        Artwork privateArt = new Artwork();
        privateArt.setId(2L);
        privateArt.setAuthorUserId(77L);
        privateArt.setVisibility("PRIVATE");
        privateArt.setPublishStatus("PUBLISHED");
        privateArt.setModerationStatus("APPROVED");
        when(artworkMapper.selectById(1L)).thenReturn(publicArt);
        when(artworkMapper.selectById(2L)).thenReturn(privateArt);

        Fursona fursona = new Fursona();
        fursona.setId(5L);
        fursona.setOwnerUserId(77L);
        fursona.setName("Fox");
        fursona.setVisibility("PUBLIC");
        when(fursonaMapper.selectById(5L)).thenReturn(fursona);

        UserProfileShowcase showcase = new UserProfileShowcase();
        showcase.setUserId(77L);
        showcase.setFeaturedFursonaId(5L);
        showcase.setPinnedArtworkIds(List.of(1L, 2L));
        when(showcaseMapper.selectById(77L)).thenReturn(showcase);

        ApiResponse<UserProfileShowcase> res = controller.getShowcase(77L, null);
        assertThat(res.data().getPinnedArtworkIds()).containsExactly(1L);
        assertThat(res.data().getFeaturedFursonaId()).isEqualTo(5L);
    }

    @Test
    void facetedAndTrendingSearchesMustRequireApprovedModeration() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(cfg, ""), Artwork.class);

        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        Artwork approved = new Artwork();
        approved.setId(1L);
        approved.setTitle("Approved");
        approved.setTags(List.of("fox"));
        approved.setVisibility("PUBLIC");
        approved.setPublishStatus("PUBLISHED");
        approved.setModerationStatus("APPROVED");
        when(artworkMapper.selectList(any())).thenReturn(List.of(approved));

        com.fuzstar.backend.platform.service.FacetedSearchService searchService =
                new com.fuzstar.backend.platform.service.FacetedSearchService(artworkMapper);
        FacetedSearchController controller = new FacetedSearchController(searchService);
        assertThat(controller.faceted(null, null, "fox", 20).data()).hasSize(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<Artwork>> facetCaptor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(artworkMapper, org.mockito.Mockito.atLeastOnce()).selectList(facetCaptor.capture());
        LambdaQueryWrapper<Artwork> facetQuery = facetCaptor.getAllValues().get(0);
        assertThat(facetQuery.getSqlSegment()).contains("moderation_status");
        assertThat(facetQuery.getParamNameValuePairs().values()).contains("APPROVED");

        assertThat(controller.trendingTags(20).data()).hasSize(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<Artwork>> trendCaptor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(artworkMapper, org.mockito.Mockito.atLeast(2)).selectList(trendCaptor.capture());
        LambdaQueryWrapper<Artwork> last = trendCaptor.getAllValues().get(trendCaptor.getAllValues().size() - 1);
        assertThat(last.getSqlSegment()).contains("moderation_status");
        assertThat(last.getParamNameValuePairs().values()).contains("APPROVED");
    }

    @Test
    void oembedFursonaShouldHideOwnersWithNonPublicProfile() {
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        FursonaMapper fursonaMapper = mock(FursonaMapper.class);
        DynamicConfigService configService = mock(DynamicConfigService.class);
        UserMapper userMapper = mock(UserMapper.class);
        UserPrivacySettingMapper privacyMapper = mock(UserPrivacySettingMapper.class);
        com.fuzstar.backend.platform.service.OEmbedShareService service =
                new com.fuzstar.backend.platform.service.OEmbedShareService(artworkMapper, fursonaMapper, configService);
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "privacyMapper", privacyMapper);
        OEmbedShareController controller = new OEmbedShareController(service);

        when(configService.getBoolean("share.oembed.enabled")).thenReturn(true);
        Fursona f = new Fursona();
        f.setId(5L);
        f.setOwnerUserId(77L);
        f.setName("Fox");
        f.setSpecies("fox");
        f.setVisibility("PUBLIC");
        when(fursonaMapper.selectById(5L)).thenReturn(f);
        when(userMapper.selectById(77L)).thenReturn(activeUser(77L));

        UserPrivacySetting privateSetting = new UserPrivacySetting();
        privateSetting.setProfileVisibility("PRIVATE");
        when(privacyMapper.selectById(77L)).thenReturn(privateSetting);
        assertThatThrownBy(() -> controller.oembed("fursona", 5L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.NOT_FOUND);

        UserPrivacySetting publicSetting = new UserPrivacySetting();
        publicSetting.setProfileVisibility("PUBLIC");
        when(privacyMapper.selectById(77L)).thenReturn(publicSetting);
        assertThat(controller.oembed("fursona", 5L).get("title")).isEqualTo("Fox");
    }

    @Test
    @SuppressWarnings("unchecked")
    void shareCardAndPublicBadgesMustNotLeakModerationOrModeratorFields() {
        UserMapper userMapper = mock(UserMapper.class);
        UserPrivacySettingMapper privacyMapper = mock(UserPrivacySettingMapper.class);
        FursonaMapper fursonaMapper = mock(FursonaMapper.class);
        FursonaImageMapper imageMapper = mock(FursonaImageMapper.class);
        ArtworkMapper artworkMapper = mock(ArtworkMapper.class);
        com.fuzstar.backend.card.ShareCardService cardService =
                new com.fuzstar.backend.card.ShareCardService(userMapper, privacyMapper, fursonaMapper, imageMapper, artworkMapper, abac());
        ShareCardController cardController = new ShareCardController(cardService);

        User u = activeUser(77L);
        u.setPrimaryFursonaId(5L);
        when(userMapper.findByUsernameActive("fox")).thenReturn(u);
        UserPrivacySetting publicSetting = new UserPrivacySetting();
        publicSetting.setProfileVisibility("PUBLIC");
        when(privacyMapper.selectById(77L)).thenReturn(publicSetting);

        Fursona f = new Fursona();
        f.setId(5L);
        f.setOwnerUserId(77L);
        f.setName("Fox");
        f.setVisibility("PUBLIC");
        when(fursonaMapper.selectById(5L)).thenReturn(f);

        Artwork a = new Artwork();
        a.setId(1L);
        a.setAuthorUserId(77L);
        a.setTitle("Art");
        a.setVisibility("PUBLIC");
        a.setModerationStatus("APPROVED");
        a.setPublishStatus("PUBLISHED");
        when(artworkMapper.selectList(any())).thenReturn(List.of(a));

        Map<String, Object> card = cardController.userCard("fox", null).data();
        Map<String, Object> primary = (Map<String, Object>) card.get("primaryFursona");
        Map<String, Object> sample = ((List<Map<String, Object>>) card.get("sampleArtworks")).get(0);
        assertThat(primary).containsKeys("id", "name", "species");
        assertThat(primary).doesNotContainKeys("deletedAt", "updatedAt");
        assertThat(sample).containsKeys("id", "title", "likeCount");
        assertThat(sample).doesNotContainKeys("moderationStatus", "publishStatus", "deletedAt", "updatedAt", "scheduledPublishAt");

        UserBadge ub = new UserBadge();
        ub.setId(9L);
        ub.setUserId(77L);
        ub.setBadgeId(3L);
        ub.setGrantedBy(1L);
        ub.setGrantReason("internal moderation note");
        ub.setPinned(true);
        ub.setGrantedAt(OffsetDateTime.now());
        var dto = CommunityEngagementController.toPublicBadge(ub);
        assertThat(dto.badgeId()).isEqualTo(3L);
        assertThat(dto.pinned()).isTrue();
        List<String> fields = Arrays.stream(CommunityEngagementController.PublicUserBadge.class.getRecordComponents())
                .map(rc -> rc.getName()).toList();
        assertThat(fields).doesNotContain("grantReason", "grantedBy");
    }
}
