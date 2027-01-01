package com.fuzstar.backend.prompt.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.prompt.mapper.CommunityPromptMapper;
import com.fuzstar.backend.prompt.model.CommunityPrompt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommunityPromptServiceTest {

    @Mock
    private CommunityPromptMapper promptMapper;
    @Mock
    private ArtworkMapper artworkMapper;
    @Mock
    private SensitiveWordSafetyAdapter safety;
    @InjectMocks
    private CommunityPromptService service;

    @Test
    void detail_filtersArtworksByMatchingTagCaseInsensitively() {
        CommunityPrompt p = new CommunityPrompt();
        p.setSlug("summer-fur");
        p.setTag("summer");
        when(promptMapper.selectOne(any())).thenReturn(p);

        Artwork match = new Artwork();
        match.setId(1L);
        match.setTags(List.of("SUMMER", "fox"));
        Artwork miss = new Artwork();
        miss.setId(2L);
        miss.setTags(List.of("winter"));
        when(artworkMapper.selectList(any())).thenReturn(List.of(match, miss));

        Map<String, Object> result = service.detail("summer-fur");

        @SuppressWarnings("unchecked")
        List<Artwork> artworks = (List<Artwork>) result.get("artworks");
        assertThat(artworks).extracting(Artwork::getId).containsExactly(1L);
    }

    @Test
    void detail_missingPrompt_throwsNotFound() {
        when(promptMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> service.detail("missing"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void create_invalidSlug_throwsValidationFailed() {
        assertThatThrownBy(() -> service.create(1L, "bad slug!", "T", "D", "tag", null, null, null, "PUBLISHED"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        verify(promptMapper, never()).insert(any(CommunityPrompt.class));
    }

    @Test
    void create_endAtBeforeStartAt_throwsValidationFailed() {
        when(promptMapper.selectCount(any())).thenReturn(0L);
        OffsetDateTime start = OffsetDateTime.of(2027, 6, 2, 0, 0, 0, 0, ZoneOffset.UTC);

        assertThatThrownBy(() -> service.create(1L, "summer-2027", "T", "D", "tag", null, start, start.minusHours(1), "PUBLISHED"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void create_validPromptWithHashTagPrefix_stripsHashAndInserts() {
        when(promptMapper.selectCount(any())).thenReturn(0L);
        when(safety.sanitizePlainText("Summer Prompt")).thenReturn("Summer Prompt");
        when(safety.sanitizeMarkdownText("Draw summer")).thenReturn("Draw summer");

        CommunityPrompt created = service.create(
                7L, "  Summer-2027 ", "Summer Prompt", "Draw summer", "#Summer_Art", null, null, null, null);

        ArgumentCaptor<CommunityPrompt> captor = ArgumentCaptor.forClass(CommunityPrompt.class);
        verify(promptMapper).insert(captor.capture());
        assertThat(captor.getValue().getSlug()).isEqualTo("summer-2027");
        assertThat(captor.getValue().getTag()).isEqualTo("summer_art");
        assertThat(captor.getValue().getStatus()).isEqualTo("PUBLISHED");
        assertThat(created.getCreatedBy()).isEqualTo(7L);
    }
}
