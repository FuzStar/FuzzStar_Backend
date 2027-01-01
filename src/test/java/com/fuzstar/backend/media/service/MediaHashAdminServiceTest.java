package com.fuzstar.backend.media.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.media.mapper.BlockedMediaHashMapper;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.model.BlockedMediaHash;
import com.fuzstar.backend.media.model.MediaAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MediaHashAdminServiceTest {

    @Mock
    private BlockedMediaHashMapper blockedHashMapper;
    @Mock
    private MediaAssetMapper mediaAssetMapper;
    @InjectMocks
    private MediaHashAdminService service;

    @Test
    void addBlocked_invalidHexDhash_throwsValidationFailed() {
        assertThatThrownBy(() -> service.addBlocked("not-a-hash", "spam", 1L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        verify(blockedHashMapper, never()).insert(any(BlockedMediaHash.class));
    }

    @Test
    void addBlocked_existingHash_returnsExistingWithoutInserting() {
        BlockedMediaHash existing = new BlockedMediaHash();
        existing.setDhash("0123456789abcdef");
        when(blockedHashMapper.selectOne(any())).thenReturn(existing);

        BlockedMediaHash result = service.addBlocked("0123456789ABCDEF", "dup", 1L);

        assertThat(result).isSameAs(existing);
        verify(blockedHashMapper, never()).insert(any(BlockedMediaHash.class));
    }

    @Test
    void addBlocked_newValidHash_lowercasesAndInserts() {
        when(blockedHashMapper.selectOne(any())).thenReturn(null);

        service.addBlocked("  0123456789ABCDEF  ", "  abuse  ", 7L);

        ArgumentCaptor<BlockedMediaHash> captor = ArgumentCaptor.forClass(BlockedMediaHash.class);
        verify(blockedHashMapper).insert(captor.capture());
        assertThat(captor.getValue().getDhash()).isEqualTo("0123456789abcdef");
        assertThat(captor.getValue().getReason()).isEqualTo("abuse");
        assertThat(captor.getValue().getCreatedBy()).isEqualTo(7L);
    }

    @Test
    void findSimilar_filtersByClampedHammingDistance() {
        MediaAsset close = new MediaAsset();
        close.setId(1L);
        close.setDhash("0000000000000001"); // distance 1 from all-zeros
        MediaAsset far = new MediaAsset();
        far.setId(2L);
        far.setDhash("ffffffffffffffff"); // distance 64
        when(mediaAssetMapper.selectList(any())).thenReturn(List.of(close, far));

        List<MediaAsset> result = service.findSimilar("0000000000000000", 2);

        assertThat(result).extracting(MediaAsset::getId).containsExactly(1L);
    }

    @Test
    void findSimilar_invalidHexDhash_throwsValidationFailed() {
        assertThatThrownBy(() -> service.findSimilar("zzzz", 4))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
