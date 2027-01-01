package com.fuzstar.backend.gallery.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.gallery.mapper.AlbumArtworkMapper;
import com.fuzstar.backend.gallery.mapper.AlbumMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Album;
import com.fuzstar.backend.gallery.model.AlbumArtwork;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AlbumServiceTest {

    @Mock
    private AlbumMapper albumMapper;
    @Mock
    private AlbumArtworkMapper albumArtworkMapper;
    @Mock
    private ArtworkMapper artworkMapper;
    @Mock
    private AbacPolicyEngine abac;
    @Mock
    private SensitiveWordSafetyAdapter safety;
    @InjectMocks
    private AlbumService service;

    @Test
    void create_invalidVisibility_throwsValidationFailed() {
        assertThatThrownBy(() -> service.create(1L, "Title", "Desc", null, null, "UNLISTED"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        verify(albumMapper, never()).insert(any(Album.class));
    }

    @Test
    void create_nullVisibility_defaultsToPublicAndSanitizesText() {
        when(safety.sanitizePlainText("Raw Title")).thenReturn("Clean Title");
        when(safety.sanitizeMarkdownText("Raw Desc")).thenReturn("Clean Desc");

        Album created = service.create(42L, "Raw Title", "Raw Desc", 5L, null, null);

        ArgumentCaptor<Album> captor = ArgumentCaptor.forClass(Album.class);
        verify(albumMapper).insert(captor.capture());
        assertThat(captor.getValue().getVisibility()).isEqualTo("PUBLIC");
        assertThat(captor.getValue().getTitle()).isEqualTo("Clean Title");
        assertThat(captor.getValue().getDescription()).isEqualTo("Clean Desc");
        assertThat(captor.getValue().getOwnerUserId()).isEqualTo(42L);
        assertThat(created.getConventionId()).isEqualTo(5L);
    }

    @Test
    void detail_filtersOutUnviewableArtworks() {
        Album album = new Album();
        album.setId(1L);
        album.setOwnerUserId(10L);
        album.setVisibility("PUBLIC");
        when(albumMapper.selectById(1L)).thenReturn(album);

        AlbumArtwork link1 = new AlbumArtwork();
        link1.setArtworkId(101L);
        AlbumArtwork link2 = new AlbumArtwork();
        link2.setArtworkId(102L);
        when(albumArtworkMapper.selectList(any())).thenReturn(List.of(link1, link2));

        Artwork visible = new Artwork();
        visible.setId(101L);
        visible.setAuthorUserId(10L);
        visible.setVisibility("PUBLIC");
        visible.setModerationStatus("APPROVED");
        visible.setPublishStatus("PUBLISHED");
        Artwork hidden = new Artwork();
        hidden.setId(102L);
        hidden.setAuthorUserId(10L);
        hidden.setVisibility("PRIVATE");
        hidden.setModerationStatus("APPROVED");
        hidden.setPublishStatus("PUBLISHED");
        when(artworkMapper.selectList(any())).thenReturn(List.of(visible, hidden));
        when(abac.canViewArtwork(20L, "USER", 10L, "PUBLIC", "APPROVED", "PUBLISHED")).thenReturn(true);
        when(abac.canViewArtwork(20L, "USER", 10L, "PRIVATE", "APPROVED", "PUBLISHED")).thenReturn(false);

        Map<String, Object> result = service.detail(1L, 20L, "USER");

        @SuppressWarnings("unchecked")
        List<Artwork> artworks = (List<Artwork>) result.get("artworks");
        assertThat(artworks).extracting(Artwork::getId).containsExactly(101L);
    }

    @Test
    void addArtwork_notOwner_throwsForbidden() {
        Album album = new Album();
        album.setId(1L);
        album.setOwnerUserId(10L);
        when(albumMapper.selectById(1L)).thenReturn(album);

        assertThatThrownBy(() -> service.addArtwork(1L, 99L, "USER", 101L, 0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        verify(albumArtworkMapper, never()).insert(any(AlbumArtwork.class));
    }

    @Test
    void addArtwork_alreadyLinked_returnsExistingWithoutInserting() {
        Album album = new Album();
        album.setId(1L);
        album.setOwnerUserId(10L);
        when(albumMapper.selectById(1L)).thenReturn(album);

        Artwork art = new Artwork();
        art.setId(101L);
        art.setAuthorUserId(10L);
        art.setVisibility("PUBLIC");
        art.setModerationStatus("APPROVED");
        art.setPublishStatus("PUBLISHED");
        when(artworkMapper.selectById(101L)).thenReturn(art);

        AlbumArtwork existing = new AlbumArtwork();
        existing.setAlbumId(1L);
        existing.setArtworkId(101L);
        when(albumArtworkMapper.selectOne(any())).thenReturn(existing);

        AlbumArtwork result = service.addArtwork(1L, 10L, "USER", 101L, 3);

        assertThat(result).isSameAs(existing);
        verify(albumArtworkMapper, never()).insert(any(AlbumArtwork.class));
    }

    @Test
    void delete_ownedAlbum_setsDeletedAtAndUpdates() {
        Album album = new Album();
        album.setId(1L);
        album.setOwnerUserId(10L);
        when(albumMapper.selectById(1L)).thenReturn(album);

        service.delete(1L, 10L);

        ArgumentCaptor<Album> captor = ArgumentCaptor.forClass(Album.class);
        verify(albumMapper).updateById(captor.capture());
        assertThat(captor.getValue().getDeletedAt()).isNotNull();
    }
}
