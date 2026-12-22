package com.fuzstar.backend.media.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.model.MediaAsset;
import org.springframework.stereotype.Service;

/**
 * Prevents IDOR by ensuring users can only bind/reference media assets they own.
 */
@Service
public class MediaOwnershipGuard {

    private final MediaAssetMapper mediaMapper;

    public MediaOwnershipGuard(MediaAssetMapper mediaMapper) {
        this.mediaMapper = mediaMapper;
    }

    public void assertOwned(Long userId, Long mediaId) {
        if (mediaId == null) {
            return;
        }
        MediaAsset asset = mediaMapper.selectById(mediaId);
        if (asset == null || asset.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Media asset not found: " + mediaId);
        }
        if (!userId.equals(asset.getOwnerUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Cannot reference another user's media asset");
        }
    }
}
