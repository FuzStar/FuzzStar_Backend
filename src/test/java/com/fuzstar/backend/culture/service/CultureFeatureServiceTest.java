package com.fuzstar.backend.culture.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursonaRefHotspotMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.FursonaRefHotspot;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.gallery.mapper.ArtworkFursuitTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkFursuitTag;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CultureFeatureServiceTest {

    @Mock private ArtworkMapper artworkMapper;
    @Mock private ArtworkFursuitTagMapper fursuitTagMapper;
    @Mock private FursuitMapper fursuitMapper;
    @Mock private FursonaMapper fursonaMapper;
    @Mock private FursonaRefHotspotMapper hotspotMapper;
    @Mock private UserMapper userMapper;
    @Mock private NotificationService notificationService;
    @Mock private AbacPolicyEngine abac;
    @InjectMocks
    private CultureFeatureService service;

    @Test
    void tagFursuit_otherUsersSuit_createsPendingTagAndNotifiesOwner() {
        Artwork artwork = new Artwork();
        artwork.setId(10L);
        artwork.setAuthorUserId(1L);
        artwork.setVisibility("PUBLIC");
        artwork.setModerationStatus("APPROVED");
        artwork.setPublishStatus("PUBLISHED");
        Fursuit suit = new Fursuit();
        suit.setId(20L);
        suit.setOwnerUserId(2L);
        suit.setVisibility("PUBLIC");
        suit.setName("SnowWolf");
        when(artworkMapper.selectById(10L)).thenReturn(artwork);
        when(fursuitMapper.selectById(20L)).thenReturn(suit);
        when(fursuitTagMapper.selectOne(any())).thenReturn(null);

        ArtworkFursuitTag tag = service.tagFursuit(10L, 1L, "USER", 20L);

        assertThat(tag.getClaimStatus()).isEqualTo("PENDING");
        verify(fursuitTagMapper).insert(tag);
        verify(notificationService).notifyUser(eq(2L), eq(1L), eq("FURSUIT_TAG_REQUEST"),
                eq("ARTWORK_FURSUIT_TAG"), any(), any());
    }

    @Test
    void reviewFursuitTag_alreadyReviewed_throwsConflict() {
        ArtworkFursuitTag tag = new ArtworkFursuitTag();
        tag.setId(5L);
        tag.setClaimStatus("APPROVED");
        when(fursuitTagMapper.selectById(5L)).thenReturn(tag);

        assertThatThrownBy(() -> service.reviewFursuitTag(5L, 2L, false))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void reviewFursuitTag_wrongOwner_throwsForbidden() {
        ArtworkFursuitTag tag = new ArtworkFursuitTag();
        tag.setId(5L);
        tag.setFursuitId(20L);
        tag.setClaimStatus("PENDING");
        Fursuit suit = new Fursuit();
        suit.setId(20L);
        suit.setOwnerUserId(2L);
        when(fursuitTagMapper.selectById(5L)).thenReturn(tag);
        when(fursuitMapper.selectById(20L)).thenReturn(suit);

        assertThatThrownBy(() -> service.reviewFursuitTag(5L, 99L, true))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
        verify(fursuitTagMapper, never()).updateById(any(ArtworkFursuitTag.class));
    }

    @Test
    void addHotspot_coordinatesOutOfRange_throwsValidationFailed() {
        Fursona f = new Fursona();
        f.setId(3L);
        f.setOwnerUserId(1L);
        when(fursonaMapper.selectById(3L)).thenReturn(f);

        assertThatThrownBy(() -> service.addHotspot(3L, 1L, null, "Ear", "", "#FFFFFF", 1.5, 0.5, 0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void addHotspot_invalidColorHex_throwsValidationFailed() {
        Fursona f = new Fursona();
        f.setId(3L);
        f.setOwnerUserId(1L);
        when(fursonaMapper.selectById(3L)).thenReturn(f);

        assertThatThrownBy(() -> service.addHotspot(3L, 1L, null, "Ear", "", "red", 0.5, 0.5, 0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void listCreators_filtersByRoleCaseInsensitively() {
        User artist = new User();
        artist.setId(1L);
        artist.setUsername("art");
        artist.setCreatorRoles(List.of("ARTIST"));
        User maker = new User();
        maker.setId(2L);
        maker.setUsername("maker");
        maker.setCreatorRoles(List.of("FURSUIT_MAKER"));
        when(userMapper.selectList(any())).thenReturn(List.of(artist, maker));

        List<Map<String, Object>> result = service.listCreators("artist", null, null, 20);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst()).containsEntry("username", "art");
    }

    @Test
    void exportDossier_validFursona_returnsSchemaOrgDocument() {
        Fursona f = new Fursona();
        f.setId(3L);
        f.setOwnerUserId(1L);
        f.setVisibility("PUBLIC");
        FursonaRefHotspot h = new FursonaRefHotspot();
        h.setLabel("Tail tip");
        when(fursonaMapper.selectById(3L)).thenReturn(f);
        when(hotspotMapper.selectList(any())).thenReturn(List.of(h));

        Map<String, Object> doc = service.exportDossier(3L, 2L, "USER");

        assertThat(doc)
                .containsEntry("@context", "https://schema.org")
                .containsEntry("@type", "CreativeWork")
                .containsEntry("format", "fuzzstar-fursona-dossier-v1")
                .containsEntry("fursona", f);
    }
}
