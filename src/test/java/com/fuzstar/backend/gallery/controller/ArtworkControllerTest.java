package com.fuzstar.backend.gallery.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkFursonaTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkFursonaTag;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ArtworkControllerTest {

    private ArtworkMapper artworkMapper;
    private ArtworkFursonaTagMapper tagMapper;
    private FursonaMapper fursonaMapper;
    private UserPrivacySettingMapper privacyMapper;
    private DynamicConfigService cfg;
    private SensitiveWordSafetyAdapter safety;
    private ArtworkController controller;

    @BeforeEach
    void setUp() {
        artworkMapper = mock(ArtworkMapper.class);
        tagMapper = mock(ArtworkFursonaTagMapper.class);
        fursonaMapper = mock(FursonaMapper.class);
        privacyMapper = mock(UserPrivacySettingMapper.class);
        cfg = mock(DynamicConfigService.class);
        safety = mock(SensitiveWordSafetyAdapter.class);
        when(safety.sanitizePlainText(anyString())).thenAnswer(i -> i.getArgument(0));
        when(safety.sanitizeMarkdownText(any())).thenAnswer(i -> i.getArgument(0));
        when(safety.checkText(anyString())).thenReturn(ContentSafetyGateway.SafetyCheckResult.pass());
        when(cfg.getBoolean("moderation.require_human_created_declaration")).thenReturn(true);
        when(cfg.getString("moderation.mode")).thenReturn("POST_THEN_REVIEW");

        com.fuzstar.backend.gallery.service.ArtworkService service =
                new com.fuzstar.backend.gallery.service.ArtworkService(
                        artworkMapper, tagMapper, fursonaMapper, privacyMapper,
                        mock(AbacPolicyEngine.class), safety, cfg);
        controller = new ArtworkController(service);
    }

    @Test
    void shouldRejectArtworkWithoutHumanCreatedDeclaration() {
        AuthPrincipal author = new AuthPrincipal(10L, "artist", "USER", 1, "jti");
        ArtworkController.CreateArtworkRequest req = new ArtworkController.CreateArtworkRequest(
                "ARTWORK", "Title", "Desc", "[]", false, null, List.of(), "PUBLIC", List.of(), List.of());

        assertThatThrownBy(() -> controller.create(req, author))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.HUMAN_DECLARATION_REQUIRED);
    }

    @Test
    void shouldRespectReviewThenPostModeAndCreatePendingClaim() {
        when(cfg.getString("moderation.mode")).thenReturn("REVIEW_THEN_POST");
        Fursona other = new Fursona();
        other.setId(55L);
        other.setOwnerUserId(20L);
        when(fursonaMapper.selectById(55L)).thenReturn(other);

        UserPrivacySetting privacy = new UserPrivacySetting();
        privacy.setFursonaTagApproval("REQUIRE_APPROVAL");
        when(privacyMapper.selectById(20L)).thenReturn(privacy);

        AuthPrincipal author = new AuthPrincipal(10L, "photographer", "USER", 1, "jti");
        ArtworkController.CreateArtworkRequest req = new ArtworkController.CreateArtworkRequest(
                "CON_PHOTO", "Con photo", "Nice", "[]", true, null, List.of("fursuit"), "PUBLIC", List.of(55L), List.of());

        ApiResponse<Artwork> resp = controller.create(req, author);
        assertThat(resp.data().getModerationStatus()).isEqualTo("PENDING");

        ArgumentCaptor<ArtworkFursonaTag> captor = ArgumentCaptor.forClass(ArtworkFursonaTag.class);
        verify(tagMapper).insert(captor.capture());
        assertThat(captor.getValue().getClaimStatus()).isEqualTo("PENDING");
    }
}
