package com.fuzstar.backend.fursona.service;

import com.fuzstar.backend.fursona.mapper.FursonaImageMapper;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursonaRelationMapper;
import com.fuzstar.backend.fursona.mapper.FursonaRevisionMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.FursonaRelation;
import com.fuzstar.backend.fursona.model.FursonaRevision;
import com.fuzstar.backend.gallery.mapper.ArtworkFursonaTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FursonaServiceTest {

    private FursonaMapper fursonaMapper;
    private FursonaRevisionMapper revisionMapper;
    private FursonaImageMapper imageMapper;
    private FursonaRelationMapper relationMapper;
    private NotificationService notificationService;
    private FursonaService service;

    @BeforeEach
    void setUp() {
        fursonaMapper = mock(FursonaMapper.class);
        revisionMapper = mock(FursonaRevisionMapper.class);
        imageMapper = mock(FursonaImageMapper.class);
        relationMapper = mock(FursonaRelationMapper.class);
        notificationService = mock(NotificationService.class);
        SensitiveWordSafetyAdapter safety = mock(SensitiveWordSafetyAdapter.class);
        when(safety.sanitizePlainText(any())).thenAnswer(i -> i.getArgument(0));
        when(safety.sanitizeMarkdownText(any())).thenAnswer(i -> i.getArgument(0));
        AbacPolicyEngine abac = mock(AbacPolicyEngine.class);
        when(abac.canView(any(), any(), any(), any(), any())).thenReturn(true);

        service = new FursonaService(
                fursonaMapper, revisionMapper, imageMapper, relationMapper,
                mock(ArtworkFursonaTagMapper.class), mock(ArtworkMapper.class),
                abac, safety, notificationService, JsonMapper.builder().build());
    }

    @Test
    void updateWithRevisionShouldIncrementVersionAndSaveSnapshot() {
        Fursona f = new Fursona();
        f.setId(1L);
        f.setOwnerUserId(10L);
        f.setName("SnowFox");
        f.setSpecies("Fox");
        f.setCurrentVersion(1);
        f.setTags(List.of("white"));
        when(fursonaMapper.selectById(1L)).thenReturn(f);

        Fursona updated = service.updateWithRevision(
                1L, 10L, "ArcticFox", null, null, null, "Updated tagline",
                null, null, null, null, null, null, "Renamed");

        assertThat(updated.getCurrentVersion()).isEqualTo(2);
        assertThat(updated.getName()).isEqualTo("ArcticFox");
        verify(revisionMapper).insert(any(FursonaRevision.class));
        verify(fursonaMapper).updateById(f);
    }

    @Test
    void relationWithOtherOwnerShouldBePendingAndNotifyTargetOwner() {
        Fursona source = new Fursona();
        source.setId(1L);
        source.setOwnerUserId(10L);
        source.setName("A");
        Fursona target = new Fursona();
        target.setId(2L);
        target.setOwnerUserId(20L);
        target.setName("B");
        when(fursonaMapper.selectById(1L)).thenReturn(source);
        when(fursonaMapper.selectById(2L)).thenReturn(target);

        FursonaRelation rel = service.createRelation(1L, 2L, 10L, "BEST_FRIEND", "Friends");
        assertThat(rel.getStatus()).isEqualTo("PENDING");
        verify(notificationService).notifyUser(eq(20L), eq(10L), eq("FURSONA_RELATION_REQUEST"), eq("FURSONA_RELATION"), any(), any());

        when(relationMapper.selectById(rel.getId())).thenReturn(rel);
        FursonaRelation approved = service.reviewRelation(rel.getId(), 20L, true);
        assertThat(approved.getStatus()).isEqualTo("APPROVED");
    }

    @Test
    void getGalleryShouldReturnAggregatedStructure() {
        Fursona f = new Fursona();
        f.setId(1L);
        f.setOwnerUserId(10L);
        f.setVisibility("PUBLIC");
        when(fursonaMapper.selectById(1L)).thenReturn(f);

        Map<String, Object> gallery = service.getGallery(1L, 99L, "USER");
        assertThat(gallery).containsKeys("fursona", "referenceImages", "claimedArtworks", "relations");
    }
}
