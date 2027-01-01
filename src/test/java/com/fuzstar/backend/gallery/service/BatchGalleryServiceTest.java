package com.fuzstar.backend.gallery.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.gallery.mapper.AlbumArtworkMapper;
import com.fuzstar.backend.gallery.mapper.AlbumMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkFursonaTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkFursuitTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMediaMapper;
import com.fuzstar.backend.gallery.model.Album;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BatchGalleryServiceTest {

    @Mock private ArtworkMapper artworkMapper;
    @Mock private ArtworkMediaMapper artworkMediaMapper;
    @Mock private ArtworkFursonaTagMapper fursonaTagMapper;
    @Mock private ArtworkFursuitTagMapper fursuitTagMapper;
    @Mock private AlbumMapper albumMapper;
    @Mock private AlbumArtworkMapper albumArtworkMapper;
    @Mock private MediaOwnershipGuard mediaOwnershipGuard;
    @Mock private DynamicConfigService configService;
    @Mock private SensitiveWordSafetyAdapter safety;
    @Mock private AbacPolicyEngine abac;
    @Mock private FursonaMapper fursonaMapper;
    @Mock private FursuitMapper fursuitMapper;
    @Mock private ModerationTaskMapper taskMapper;
    @Mock private UserPrivacySettingMapper privacyMapper;
    @Mock private ConventionMapper conventionMapper;
    @Mock private NotificationService notificationService;
    @InjectMocks
    private BatchGalleryService service;

    @Test
    void batchImport_missingHumanDeclaration_throwsHumanDeclarationRequired() {
        when(configService.getBoolean("moderation.require_human_created_declaration")).thenReturn(true);

        assertThatThrownBy(() -> service.batchImport(
                1L, "USER", List.of(10L), null, null, "CON_PHOTO", "Photo", "desc",
                List.of(), null, true, false, null, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.HUMAN_DECLARATION_REQUIRED);

        verify(artworkMapper, never()).insert(any(Artwork.class));
    }

    @Test
    void batchImport_moreThan30Images_throwsValidationFailed() {
        List<Long> ids = LongStream.rangeClosed(1, 31).boxed().toList();

        assertThatThrownBy(() -> service.batchImport(
                1L, "USER", ids, null, null, "CON_PHOTO", "Photo", "desc",
                List.of(), null, true, true, null, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void batchImport_duplicateMediaIds_throwsValidationFailed() {
        assertThatThrownBy(() -> service.batchImport(
                1L, "USER", List.of(10L, 10L), null, null, "CON_PHOTO", "Photo", "desc",
                List.of(), null, true, true, null, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void batchImport_foreignAlbum_throwsForbidden() {
        Album foreign = new Album();
        foreign.setId(5L);
        foreign.setOwnerUserId(99L);
        when(safety.sanitizePlainText(anyString())).thenAnswer(i -> i.getArgument(0));
        when(safety.sanitizeMarkdownText(anyString())).thenAnswer(i -> i.getArgument(0));
        when(safety.checkText(anyString())).thenReturn(new ContentSafetyGateway.SafetyCheckResult(
                ContentSafetyGateway.Decision.PASS, ""));
        when(albumMapper.selectById(5L)).thenReturn(foreign);

        assertThatThrownBy(() -> service.batchImport(
                1L, "USER", List.of(10L), 5L, null, "CON_PHOTO", "Photo", "desc",
                List.of(), null, true, true, null, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void batchImport_reviewDecision_insertsPendingArtworksAndModerationTasks() {
        when(safety.sanitizePlainText(anyString())).thenAnswer(i -> i.getArgument(0));
        when(safety.sanitizeMarkdownText(anyString())).thenAnswer(i -> i.getArgument(0));
        when(safety.checkText(anyString())).thenReturn(new ContentSafetyGateway.SafetyCheckResult(
                ContentSafetyGateway.Decision.REVIEW, "Needs manual check"));

        List<Artwork> created = service.batchImport(
                1L, "USER", List.of(10L, 20L), null, null, "CON_PHOTO", "ConSet", "desc",
                List.of("fursuit", "fursuit"), null, true, true, null, null);

        assertThat(created).hasSize(2);
        assertThat(created).extracting(Artwork::getTitle).containsExactly("ConSet #1", "ConSet #2");
        assertThat(created).allMatch(a -> "PENDING".equals(a.getModerationStatus()));
        assertThat(created.getFirst().getTags()).containsExactly("fursuit");
        verify(mediaOwnershipGuard).assertOwned(1L, 10L);
        verify(mediaOwnershipGuard).assertOwned(1L, 20L);
        verify(artworkMapper, times(2)).insert(any(Artwork.class));
        verify(taskMapper, times(2)).insert(any(ModerationTask.class));
    }
}
