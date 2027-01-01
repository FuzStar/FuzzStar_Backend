package com.fuzstar.backend.convention.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.convention.mapper.ConventionCheckinMapper;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.convention.model.ConventionCheckin;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConventionServiceTest {

    @Mock
    private ConventionMapper conventionMapper;
    @Mock
    private ConventionCheckinMapper checkinMapper;
    @Mock
    private ArtworkMapper artworkMapper;
    @Mock
    private SensitiveWordSafetyAdapter safety;
    @Mock
    private FursonaMapper fursonaMapper;
    @Mock
    private AbacPolicyEngine abac;
    @InjectMocks
    private ConventionService service;

    @Test
    void create_invalidSlug_throwsValidationFailed() {
        LocalDate d = LocalDate.of(2027, 5, 1);
        assertThatThrownBy(() -> service.create(
                1L, "INVALID SLUG!", "Name", "Shanghai", "Hall", d, d, "sum", "md", null, ""))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        verify(conventionMapper, never()).insert(any(Convention.class));
    }

    @Test
    void create_duplicateSlug_throwsConflict() {
        LocalDate d = LocalDate.of(2027, 5, 1);
        when(conventionMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.create(
                1L, "furfest-2027", "Name", "Shanghai", "Hall", d, d, "sum", "md", null, ""))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void create_endDateBeforeStartDate_throwsValidationFailed() {
        LocalDate start = LocalDate.of(2027, 5, 3);
        LocalDate end = LocalDate.of(2027, 5, 1);
        when(conventionMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> service.create(
                1L, "furfest-2027", "Name", "Shanghai", "Hall", start, end, "sum", "md", null, ""))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void create_nonHttpOfficialInfoUrl_throwsValidationFailed() {
        LocalDate d = LocalDate.of(2027, 5, 1);
        when(conventionMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> service.create(
                1L, "furfest-2027", "Name", "Shanghai", "Hall", d, d, "sum", "md", null, "javascript:alert(1)"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void checkin_foreignFursona_throwsForbidden() {
        Convention con = new Convention();
        con.setId(10L);
        when(conventionMapper.selectOne(any())).thenReturn(con);

        Fursona foreign = new Fursona();
        foreign.setId(55L);
        foreign.setOwnerUserId(999L);
        when(fursonaMapper.selectById(55L)).thenReturn(foreign);

        assertThatThrownBy(() -> service.checkin("furfest-2027", 1L, 55L, "FURSUITING", "hi"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        verify(checkinMapper, never()).insert(any(ConventionCheckin.class));
    }

    @Test
    void listCheckins_hidesCheckinsWhoseFursonaIsNotViewable() {
        Convention con = new Convention();
        con.setId(10L);
        when(conventionMapper.selectOne(any())).thenReturn(con);

        ConventionCheckin publicCheckin = new ConventionCheckin();
        publicCheckin.setFursonaId(1L);
        publicCheckin.setCheckinType("ATTENDED");
        ConventionCheckin privateCheckin = new ConventionCheckin();
        privateCheckin.setFursonaId(2L);
        privateCheckin.setCheckinType("FURSUITING");
        when(checkinMapper.selectList(any())).thenReturn(List.of(publicCheckin, privateCheckin));
        when(checkinMapper.selectCount(any())).thenReturn(2L);

        Fursona f1 = new Fursona();
        f1.setId(1L);
        f1.setOwnerUserId(10L);
        f1.setVisibility("PUBLIC");
        Fursona f2 = new Fursona();
        f2.setId(2L);
        f2.setOwnerUserId(11L);
        f2.setVisibility("PRIVATE");
        when(fursonaMapper.selectById(1L)).thenReturn(f1);
        when(fursonaMapper.selectById(2L)).thenReturn(f2);
        when(abac.canView(20L, "USER", 10L, "PUBLIC", "APPROVED")).thenReturn(true);
        when(abac.canView(20L, "USER", 11L, "PRIVATE", "APPROVED")).thenReturn(false);

        Map<String, Object> result = service.listCheckins("furfest-2027", 20L, "USER");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        assertThat(result).containsEntry("total", 2L);
        assertThat(items).hasSize(1);
        assertThat(items.getFirst()).containsEntry("fursonaId", 1L);
    }
}
