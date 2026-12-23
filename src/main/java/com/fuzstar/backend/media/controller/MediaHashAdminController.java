package com.fuzstar.backend.media.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.media.mapper.BlockedMediaHashMapper;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.model.BlockedMediaHash;
import com.fuzstar.backend.media.model.MediaAsset;
import com.fuzstar.backend.media.pipeline.ImageSanitizerPipeline;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
@Tag(name = "Media Perceptual Hash Anti-Theft & Blocklist")
public class MediaHashAdminController {

    private final BlockedMediaHashMapper blockedHashMapper;
    private final MediaAssetMapper mediaAssetMapper;

    public MediaHashAdminController(BlockedMediaHashMapper blockedHashMapper,
                                    MediaAssetMapper mediaAssetMapper) {
        this.blockedHashMapper = blockedHashMapper;
        this.mediaAssetMapper = mediaAssetMapper;
    }

    @GetMapping("/media-hashes/blocked")
    public ApiResponse<List<BlockedMediaHash>> listBlocked() {
        return ApiResponse.ok(blockedHashMapper.selectList(new LambdaQueryWrapper<BlockedMediaHash>()
                .orderByDesc(BlockedMediaHash::getCreatedAt)));
    }

    @PostMapping("/media-hashes/blocked")
    @Operation(summary = "Add a 16-hex perceptual dHash to the image blocklist")
    public ApiResponse<BlockedMediaHash> addBlocked(@Valid @RequestBody AddHashRequest req,
                                                    @AuthenticationPrincipal AuthPrincipal principal) {
        String h = req.dhash().trim().toLowerCase(Locale.ROOT);
        if (!h.matches("^[0-9a-f]{16}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "dHash must be 16 hex characters");
        }
        BlockedMediaHash existing = blockedHashMapper.selectOne(new LambdaQueryWrapper<BlockedMediaHash>()
                .eq(BlockedMediaHash::getDhash, h));
        if (existing != null) {
            return ApiResponse.ok(existing);
        }
        BlockedMediaHash row = new BlockedMediaHash();
        row.setDhash(h);
        row.setReason(req.reason() == null ? "" : req.reason().trim());
        row.setCreatedBy(principal.userId());
        row.setCreatedAt(OffsetDateTime.now());
        blockedHashMapper.insert(row);
        return ApiResponse.ok(row);
    }

    @DeleteMapping("/media-hashes/blocked/{id}")
    public ApiResponse<Void> deleteBlocked(@PathVariable Long id) {
        blockedHashMapper.deleteById(id);
        return ApiResponse.ok();
    }

    @GetMapping("/media/similar")
    @Operation(summary = "Find uploaded images within Hamming distance threshold of a given dHash")
    public ApiResponse<List<MediaAsset>> findSimilar(@RequestParam String dhash,
                                                     @RequestParam(defaultValue = "8") int maxDistance) {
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
        List<MediaAsset> matches = recent.stream()
                .filter(m -> ImageSanitizerPipeline.hammingDistance(target, m.getDhash()) <= safeDist)
                .toList();
        return ApiResponse.ok(matches);
    }

    public record AddHashRequest(
            @NotBlank @Pattern(regexp = "^[0-9a-fA-F]{16}$") String dhash,
            @Size(max = 500) String reason) {}
}
