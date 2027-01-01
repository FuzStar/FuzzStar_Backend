package com.fuzstar.backend.media.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.media.mapper.BlockedMediaHashMapper;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.model.BlockedMediaHash;
import com.fuzstar.backend.media.model.MediaAsset;
import com.fuzstar.backend.media.pipeline.ImageSanitizerPipeline;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class MediaHashAdminService {

    private final BlockedMediaHashMapper blockedHashMapper;
    private final MediaAssetMapper mediaAssetMapper;
    @Autowired(required = false)
    private MediaService mediaService;

    public MediaHashAdminService(BlockedMediaHashMapper blockedHashMapper,
                                 MediaAssetMapper mediaAssetMapper) {
        this.blockedHashMapper = blockedHashMapper;
        this.mediaAssetMapper = mediaAssetMapper;
    }

    public List<BlockedMediaHash> listBlocked() {
        return blockedHashMapper.selectList(new LambdaQueryWrapper<BlockedMediaHash>()
                .orderByDesc(BlockedMediaHash::getCreatedAt));
    }

    public BlockedMediaHash addBlocked(String dhash, String reason, Long actorId) {
        String h = dhash.trim().toLowerCase(Locale.ROOT);
        if (!h.matches("^[0-9a-f]{16}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "dHash must be 16 hex characters");
        }
        BlockedMediaHash existing = blockedHashMapper.selectOne(new LambdaQueryWrapper<BlockedMediaHash>()
                .eq(BlockedMediaHash::getDhash, h));
        if (existing != null) {
            return existing;
        }
        BlockedMediaHash row = new BlockedMediaHash();
        row.setDhash(h);
        row.setReason(reason == null ? "" : reason.trim());
        row.setCreatedBy(actorId);
        row.setCreatedAt(OffsetDateTime.now());
        blockedHashMapper.insert(row);
        if (mediaService != null) {
            mediaService.evictBlockedHashCache();
        }
        return row;
    }

    public void deleteBlocked(Long id) {
        blockedHashMapper.deleteById(id);
        if (mediaService != null) {
            mediaService.evictBlockedHashCache();
        }
    }

    public List<MediaAsset> findSimilar(String dhash, int maxDistance) {
        String target = dhash.trim().toLowerCase(Locale.ROOT);
        if (!target.matches("^[0-9a-f]{16}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "dHash must be 16 hex characters");
        }
        int safeDist = Math.max(0, Math.min(20, maxDistance));
        List<MediaAsset> recent = mediaAssetMapper.selectList(new LambdaQueryWrapper<MediaAsset>()
                .isNull(MediaAsset::getDeletedAt)
                .ne(MediaAsset::getDhash, "")
                .orderByDesc(MediaAsset::getCreatedAt)
                .last("LIMIT 500"));
        return recent.stream()
                .filter(m -> ImageSanitizerPipeline.hammingDistance(target, m.getDhash()) <= safeDist)
                .toList();
    }
}
