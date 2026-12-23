package com.fuzstar.backend.ecosystem;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.ecosystem.mapper.*;
import com.fuzstar.backend.ecosystem.model.ConventionChecklistItem;
import com.fuzstar.backend.ecosystem.model.ConventionChecklist;
import com.fuzstar.backend.ecosystem.model.FursonaColorPalette;
import com.fuzstar.backend.ecosystem.model.FursuitCareLog;
import com.fuzstar.backend.ecosystem.service.ColorPaletteAndCareService;
import org.junit.jupiter.api.Test;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ColorPaletteCareAndChecklistTest {

    @Test
    void paletteExtractionValidationCareLogsAndChecklistsShouldWork() {
        FursonaColorPaletteMapper paletteMapper = mock(FursonaColorPaletteMapper.class);
        FursuitCareLogMapper careMapper = mock(FursuitCareLogMapper.class);
        ConventionChecklistMapper listMapper = mock(ConventionChecklistMapper.class);
        ConventionChecklistItemMapper itemMapper = mock(ConventionChecklistItemMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getInt("palette.max_colors")).thenReturn(5);

        BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0xFF, 0x80, 0x00));
        g.fillRect(0, 0, 32, 32);
        g.dispose();

        List<String> extracted = ColorPaletteAndCareService.extractHexPalette(img, 3);
        assertThat(extracted).isNotEmpty();
        assertThat(extracted.get(0)).startsWith("#");

        ColorPaletteAndCareService svc = new ColorPaletteAndCareService(
                paletteMapper, careMapper, listMapper, itemMapper, cfg);

        assertThatThrownBy(() -> svc.savePalette(1L, "Bad", List.of("not-hex"), null, 10L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        FursonaColorPalette saved = svc.savePalette(1L, "Main", List.of("#ff8800", "#112233"), 5L, 10L);
        assertThat(saved.getHexColors()).containsExactly("#FF8800", "#112233");

        FursuitCareLog care = svc.addCareLog(2L, "wash", "Gentle soap", "Box 60x40", OffsetDateTime.now(),
                OffsetDateTime.now().plusDays(14), 10L);
        assertThat(care.getCareType()).isEqualTo("WASH");

        ConventionChecklistItem item = new ConventionChecklistItem();
        item.setId(50L);
        item.setChecklistId(9L);
        item.setChecked(false);
        ConventionChecklist checklist = new ConventionChecklist();
        checklist.setId(9L);
        checklist.setUserId(10L);
        when(listMapper.selectById(9L)).thenReturn(checklist);
        when(itemMapper.selectById(50L)).thenReturn(item);
        svc.toggleChecklistItem(50L, 10L, "USER", true);
        when(itemMapper.selectList(any())).thenReturn(List.of(item));
        Map<String, Object> progress = svc.getChecklistProgress(9L, 10L, "USER");
        assertThat(progress.get("completed")).isEqualTo(1L);
    }
}
