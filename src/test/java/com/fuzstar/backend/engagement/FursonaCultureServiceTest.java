package com.fuzstar.backend.engagement;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.engagement.mapper.*;
import com.fuzstar.backend.engagement.model.*;
import com.fuzstar.backend.engagement.service.FursonaCultureService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FursonaCultureServiceTest {

    @Test
    void relationshipsGiftArtSlidesAndWipShouldWork() {
        FursonaRelationshipMapper relMapper = mock(FursonaRelationshipMapper.class);
        FursonaGiftArtMapper giftMapper = mock(FursonaGiftArtMapper.class);
        ArtworkSlideMapper slideMapper = mock(ArtworkSlideMapper.class);
        FursuitMakerMapper makerMapper = mock(FursuitMakerMapper.class);
        FursuitWipStepMapper wipMapper = mock(FursuitWipStepMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);

        when(cfg.getBoolean("feature.fursona_relationships.enabled")).thenReturn(true);
        when(cfg.getBoolean("feature.gift_art.enabled")).thenReturn(true);
        when(cfg.getInt("engagement.artwork.max_slides")).thenReturn(2);

        FursonaCultureService svc = new FursonaCultureService(
                relMapper, giftMapper, slideMapper, makerMapper, wipMapper, cfg);

        assertThatThrownBy(() -> svc.requestRelationship(1L, 1L, "SIBLING", "", 10L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.BAD_REQUEST);

        FursonaRelationship rel = svc.requestRelationship(1L, 2L, "partner", "lore", 10L);
        rel.setId(100L);
        when(relMapper.selectById(100L)).thenReturn(rel);
        FursonaRelationship accepted = svc.respondRelationship(100L, 20L, true);
        assertThat(accepted.getStatus()).isEqualTo("ACCEPTED");

        FursonaGiftArt gift = svc.tagGiftArt(55L, 2L, 10L, "Birthday gift!");
        gift.setId(200L);
        when(giftMapper.selectById(200L)).thenReturn(gift);
        assertThat(svc.respondGiftArt(200L, 20L, true).getStatus()).isEqualTo("APPROVED");

        assertThatThrownBy(() -> svc.replaceSlides(55L, List.of(
                new FursonaCultureService.SlideInput(1L, "a", "a"),
                new FursonaCultureService.SlideInput(2L, "b", "b"),
                new FursonaCultureService.SlideInput(3L, "c", "c"))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        svc.replaceSlides(55L, List.of(new FursonaCultureService.SlideInput(1L, "Sketch", "Line sketch")));
        verify(slideMapper, times(1)).insert(any(ArtworkSlide.class));

        FursuitMaker maker = svc.createMakerProfile(10L, "StarPaws", List.of("Kemono"), "SHOWCASE_ONLY", "https://example.com", "Craft studio");
        assertThat(maker.getStudioName()).isEqualTo("StarPaws");
        maker.setId(1L);
        when(makerMapper.selectById(1L)).thenReturn(maker);
        FursuitWipStep wip = svc.addWipStep(8L, 1L, "furring", "Head furring done", 99L, 10L);
        assertThat(wip.getStage()).isEqualTo("FURRING");
    }
}
