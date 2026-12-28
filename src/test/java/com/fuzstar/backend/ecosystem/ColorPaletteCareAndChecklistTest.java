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
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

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

    @Test
    void palettesAndCareLogsShouldEnforceOwnerPrivacyAndDeletedStatus() {
        FursonaColorPaletteMapper paletteMapper = mock(FursonaColorPaletteMapper.class);
        FursuitCareLogMapper careMapper = mock(FursuitCareLogMapper.class);
        ConventionChecklistMapper listMapper = mock(ConventionChecklistMapper.class);
        ConventionChecklistItemMapper itemMapper = mock(ConventionChecklistItemMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        FursonaMapper fursonaMapper = mock(FursonaMapper.class);
        FursuitMapper fursuitMapper = mock(FursuitMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        UserPrivacySettingMapper privacyMapper = mock(UserPrivacySettingMapper.class);

        ColorPaletteAndCareService svc = new ColorPaletteAndCareService(
                paletteMapper, careMapper, listMapper, itemMapper, cfg);
        ReflectionTestUtils.setField(svc, "fursonaMapper", fursonaMapper);
        ReflectionTestUtils.setField(svc, "fursuitMapper", fursuitMapper);
        ReflectionTestUtils.setField(svc, "userMapper", userMapper);
        ReflectionTestUtils.setField(svc, "privacyMapper", privacyMapper);

        Fursona fursona = new Fursona();
        fursona.setId(1L);
        fursona.setOwnerUserId(10L);
        fursona.setVisibility("PUBLIC");
        when(fursonaMapper.selectById(1L)).thenReturn(fursona);

        Fursuit fursuit = new Fursuit();
        fursuit.setId(2L);
        fursuit.setOwnerUserId(10L);
        fursuit.setVisibility("PUBLIC");
        when(fursuitMapper.selectById(2L)).thenReturn(fursuit);

        User owner = new User();
        owner.setId(10L);
        owner.setStatus("ACTIVE");
        when(userMapper.selectById(10L)).thenReturn(owner);

        UserPrivacySetting privacy = new UserPrivacySetting();
        privacy.setUserId(10L);
        privacy.setProfileVisibility("PRIVATE");
        when(privacyMapper.selectById(10L)).thenReturn(privacy);

        assertThatThrownBy(() -> svc.listPalettes(1L, 99L, "USER"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> svc.listCareLogs(2L, 99L, "USER"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> svc.listDueReminders(2L, OffsetDateTime.now().plusDays(7), 99L, "USER"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);

        when(paletteMapper.selectList(any())).thenReturn(List.of());
        when(careMapper.selectList(any())).thenReturn(List.of());
        assertThat(svc.listPalettes(1L, 10L, "USER")).isEmpty();
        assertThat(svc.listCareLogs(2L, 10L, "USER")).isEmpty();

        owner.setStatus("DELETED");
        assertThatThrownBy(() -> svc.listPalettes(1L, 10L, "USER"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.NOT_FOUND);
        assertThatThrownBy(() -> svc.listCareLogs(2L, 99L, "USER"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.NOT_FOUND);
    }
}
