package com.fuzstar.backend.ecosystem;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.ecosystem.mapper.*;
import com.fuzstar.backend.ecosystem.model.*;
import com.fuzstar.backend.ecosystem.service.ClubsAndExchangeService;
import com.fuzstar.backend.ecosystem.service.ProvenanceAndI18nService;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ClubsProvenanceAndI18nTest {

    @Test
    void clubsExchangeProvenanceChainAndI18nShouldWork() {
        CommunityClubMapper clubMapper = mock(CommunityClubMapper.class);
        ClubMemberMapper memberMapper = mock(ClubMemberMapper.class);
        ArtExchangeEventMapper eventMapper = mock(ArtExchangeEventMapper.class);
        ArtExchangeEntryMapper entryMapper = mock(ArtExchangeEntryMapper.class);
        ArtworkProvenanceRecordMapper provMapper = mock(ArtworkProvenanceRecordMapper.class);
        ContentTranslationMapper transMapper = mock(ContentTranslationMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);

        when(cfg.getBoolean("feature.clubs.enabled")).thenReturn(true);
        when(cfg.getBoolean("feature.art_exchange.enabled")).thenReturn(true);
        when(cfg.getBoolean("feature.provenance.enabled")).thenReturn(true);
        when(cfg.getBoolean("feature.i18n_translations.enabled")).thenReturn(true);
        when(cfg.getCsvList("i18n.supported_locales")).thenReturn(List.of("zh-CN", "en-US", "ja-JP"));

        ClubsAndExchangeService clubs = new ClubsAndExchangeService(clubMapper, memberMapper, eventMapper, entryMapper, cfg);
        CommunityClub club = clubs.createClub("snow-leopard", "Snow Leopard", "Art group", "SPECIES", 1L);
        club.setId(10L);
        when(clubMapper.selectById(10L)).thenReturn(club);
        when(memberMapper.selectCount(any())).thenReturn(0L);
        clubs.joinClub(10L, 2L);
        assertThat(club.getMemberCount()).isEqualTo(2);

        ArtExchangeEvent ev = clubs.createExchangeEvent("Winter Trade", "Cozy", OffsetDateTime.now(), OffsetDateTime.now().plusDays(14), 1L, "ADMIN");
        assertThat(ev.getStatus()).isEqualTo("OPEN");

        ProvenanceAndI18nService prov = new ProvenanceAndI18nService(provMapper, transMapper, cfg);
        when(provMapper.selectOne(any())).thenReturn(null);
        String sha1 = "a".repeat(64);
        String sha2 = "b".repeat(64);
        ArtworkProvenanceRecord v1 = prov.appendProvenance(77L, sha1, List.of(1L), "Sketch", 1L);
        assertThat(v1.getVersionNo()).isEqualTo(1);
        when(provMapper.selectOne(any())).thenReturn(v1);
        ArtworkProvenanceRecord v2 = prov.appendProvenance(77L, sha2, List.of(1L, 2L), "Final", 1L);
        assertThat(v2.getPrevHash()).isEqualTo(v1.getEntryHash());

        when(provMapper.selectList(any())).thenReturn(List.of(v1, v2));
        Map<String, Object> bundle = prov.verifyAndExportBundle(77L);
        assertThat(bundle.get("valid")).isEqualTo(true);

        assertThatThrownBy(() -> prov.upsertTranslation("ARTWORK", 77L, "xx-YY", "T", "D", 1L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);

        ContentTranslation tr = prov.upsertTranslation("ARTWORK", 77L, "en-US", "Snow Fox", "English bio", 1L);
        assertThat(tr.getLocale()).isEqualTo("en-US");
    }
}
