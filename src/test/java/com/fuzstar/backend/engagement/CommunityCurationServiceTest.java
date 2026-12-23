package com.fuzstar.backend.engagement;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.engagement.mapper.*;
import com.fuzstar.backend.engagement.model.*;
import com.fuzstar.backend.engagement.service.CommunityCurationService;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CommunityCurationServiceTest {

    @Test
    void guestbookCollectionsSocialCardsAndCwShouldWork() {
        GuestbookEntryMapper gbMapper = mock(GuestbookEntryMapper.class);
        CuratedCollectionMapper colMapper = mock(CuratedCollectionMapper.class);
        CuratedCollectionItemMapper itemMapper = mock(CuratedCollectionItemMapper.class);
        SocialCardMapper cardMapper = mock(SocialCardMapper.class);
        ArtworkContentWarningMapper cwMapper = mock(ArtworkContentWarningMapper.class);
        UserCwPreferenceMapper prefMapper = mock(UserCwPreferenceMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);

        when(cfg.getBoolean("feature.guestbook.enabled")).thenReturn(true);
        when(cfg.getBoolean("feature.curated_collections.enabled")).thenReturn(true);
        when(cfg.getBoolean("feature.social_cards.enabled")).thenReturn(true);
        when(cfg.getInt("engagement.social_card.max_ttl_days")).thenReturn(30);
        when(cfg.getCsvList("engagement.cw.allowed_tags")).thenReturn(List.of("SPOILER", "FLASHING_LIGHTS"));

        CommunityCurationService svc = new CommunityCurationService(
                gbMapper, colMapper, itemMapper, cardMapper, cwMapper, prefMapper, cfg);

        GuestbookEntry entry = svc.postGuestbook("user", 1L, 2L, "Nice fursuit!");
        assertThat(entry.getTargetType()).isEqualTo("USER");

        CuratedCollection col = svc.createCollection(1L, "2026 Highlights", "Best shots", "PUBLIC");
        col.setId(50L);
        when(colMapper.selectById(50L)).thenReturn(col);
        assertThatThrownBy(() -> svc.addItemToCollection(50L, 999L, 10L, "nope", 0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
        CuratedCollectionItem item = svc.addItemToCollection(50L, 1L, 10L, "love it", 0);
        assertThat(item.getArtworkId()).isEqualTo(10L);

        SocialCard card = svc.publishSocialCard(1L, "Looking for con buddies", "Shanghai",
                List.of("FOX"), List.of("PHOTO"), List.of("FurryChina"), "qq:12345", true, 90);
        assertThat(card.getExpiresAt()).isBefore(OffsetDateTime.now().plusDays(31));
        when(cardMapper.selectList(any())).thenReturn(List.of(card));
        List<SocialCard> viewedByOther = svc.listActiveSocialCards(2L);
        assertThat(viewedByOther.get(0).getExternalContactHint()).isEmpty();

        assertThatThrownBy(() -> svc.setArtworkWarnings(10L, List.of("UNKNOWN_TAG")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(svc.setArtworkWarnings(10L, List.of("spoiler"))).containsExactly("SPOILER");

        UserCwPreference pref = svc.setUserCwPreference(2L, "spoiler", "blur");
        assertThat(pref.getAction()).isEqualTo("BLUR");
    }
}
