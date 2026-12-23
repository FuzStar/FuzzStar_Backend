package com.fuzstar.backend.gallery.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.gallery.mapper.AlbumArtworkMapper;
import com.fuzstar.backend.gallery.mapper.AlbumMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Album;
import com.fuzstar.backend.gallery.model.AlbumArtwork;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/albums")
@Tag(name = "Albums (Photographer Collections)")
public class AlbumController {

    private final AlbumMapper albumMapper;
    private final AlbumArtworkMapper albumArtworkMapper;
    private final ArtworkMapper artworkMapper;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;

    public AlbumController(AlbumMapper albumMapper,
                           AlbumArtworkMapper albumArtworkMapper,
                           ArtworkMapper artworkMapper,
                           AbacPolicyEngine abac,
                           SensitiveWordSafetyAdapter safety) {
        this.albumMapper = albumMapper;
        this.albumArtworkMapper = albumArtworkMapper;
        this.artworkMapper = artworkMapper;
        this.abac = abac;
        this.safety = safety;
    }

    @PostMapping
    @RequireFeature(configKey = "feature.albums.enabled", penaltyFeature = "CREATE_ARTWORK", blockWhenMuted = true)
    @Operation(summary = "Create a photography/artwork album")
    public ApiResponse<Album> create(@Valid @RequestBody AlbumRequest req,
                                     @AuthenticationPrincipal AuthPrincipal principal) {
        String visibility = req.visibility() == null ? "PUBLIC" : req.visibility();
        if (!List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid album visibility");
        }
        if (req.coverMediaId() != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(principal.userId(), req.coverMediaId());
        }
        Album a = new Album();
        a.setOwnerUserId(principal.userId());
        a.setTitle(safety.sanitizePlainText(req.title()));
        a.setDescription(safety.sanitizeMarkdownText(req.description()));
        a.setConventionId(req.conventionId());
        a.setCoverMediaId(req.coverMediaId());
        a.setVisibility(visibility);
        OffsetDateTime now = OffsetDateTime.now();
        a.setCreatedAt(now);
        a.setUpdatedAt(now);
        albumMapper.insert(a);
        return ApiResponse.ok(a);
    }

    @GetMapping
    @RequireFeature(configKey = "feature.albums.enabled")
    public ApiResponse<List<Album>> list(@RequestParam(required = false) Long ownerUserId,
                                         @RequestParam(required = false) Long conventionId) {
        return ApiResponse.ok(albumMapper.selectList(new LambdaQueryWrapper<Album>()
                .eq(Album::getVisibility, "PUBLIC")
                .isNull(Album::getDeletedAt)
                .eq(ownerUserId != null, Album::getOwnerUserId, ownerUserId)
                .eq(conventionId != null, Album::getConventionId, conventionId)
                .orderByDesc(Album::getCreatedAt)
                .last("LIMIT 50")));
    }

    @GetMapping("/{id}")
    @RequireFeature(configKey = "feature.albums.enabled")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long id,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        Album a = requireExisting(id);
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanView(viewerId, role, a.getOwnerUserId(), a.getVisibility(), "APPROVED");

        List<Long> artworkIds = albumArtworkMapper.selectList(new LambdaQueryWrapper<AlbumArtwork>()
                        .eq(AlbumArtwork::getAlbumId, id)
                        .orderByAsc(AlbumArtwork::getSortOrder, AlbumArtwork::getCreatedAt))
                .stream().map(AlbumArtwork::getArtworkId).toList();
        List<Artwork> artworks = artworkIds.isEmpty() ? List.of() :
                artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                                .in(Artwork::getId, artworkIds)
                                .isNull(Artwork::getDeletedAt))
                        .stream()
                        .filter(art -> abac.canViewArtwork(viewerId, role, art.getAuthorUserId(), art.getVisibility(),
                                art.getModerationStatus(), art.getPublishStatus()))
                        .toList();
        return ApiResponse.ok(Map.of("album", a, "artworks", artworks));
    }

    @PostMapping("/{id}/artworks")
    @RequireFeature(configKey = "feature.albums.enabled", blockWhenMuted = true)
    public ApiResponse<AlbumArtwork> addArtwork(@PathVariable Long id,
                                                @Valid @RequestBody AddArtworkRequest req,
                                                @AuthenticationPrincipal AuthPrincipal principal) {
        Album a = requireOwned(id, principal.userId());
        Artwork art = artworkMapper.selectById(req.artworkId());
        if (art == null || art.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        abac.assertCanViewArtwork(principal.userId(), principal.role(), art.getAuthorUserId(), art.getVisibility(),
                art.getModerationStatus(), art.getPublishStatus());
        AlbumArtwork existing = albumArtworkMapper.selectOne(new LambdaQueryWrapper<AlbumArtwork>()
                .eq(AlbumArtwork::getAlbumId, a.getId())
                .eq(AlbumArtwork::getArtworkId, art.getId()));
        if (existing != null) {
            return ApiResponse.ok(existing);
        }
        AlbumArtwork link = new AlbumArtwork();
        link.setAlbumId(a.getId());
        link.setArtworkId(art.getId());
        link.setSortOrder(req.sortOrder() == null ? 0 : req.sortOrder());
        link.setCreatedAt(OffsetDateTime.now());
        albumArtworkMapper.insert(link);
        return ApiResponse.ok(link);
    }

    @DeleteMapping("/{id}/artworks/{artworkId}")
    public ApiResponse<Void> removeArtwork(@PathVariable Long id,
                                           @PathVariable Long artworkId,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        requireOwned(id, principal.userId());
        albumArtworkMapper.delete(new LambdaQueryWrapper<AlbumArtwork>()
                .eq(AlbumArtwork::getAlbumId, id)
                .eq(AlbumArtwork::getArtworkId, artworkId));
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        Album a = requireOwned(id, principal.userId());
        a.setDeletedAt(OffsetDateTime.now());
        a.setUpdatedAt(OffsetDateTime.now());
        albumMapper.updateById(a);
        return ApiResponse.ok();
    }

    private Album requireExisting(Long id) {
        Album a = albumMapper.selectById(id);
        if (a == null || a.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Album not found");
        }
        return a;
    }

    private Album requireOwned(Long id, Long ownerId) {
        Album a = requireExisting(id);
        if (!a.getOwnerUserId().equals(ownerId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this album");
        }
        return a;
    }

    public record AlbumRequest(@NotBlank String title, String description, Long conventionId, Long coverMediaId, String visibility) {}
    public record AddArtworkRequest(@NotNull Long artworkId, Integer sortOrder) {}
}
