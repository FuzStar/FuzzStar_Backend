package com.fuzstar.backend.gallery.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.gallery.mapper.AlbumArtworkMapper;
import com.fuzstar.backend.gallery.mapper.AlbumMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Album;
import com.fuzstar.backend.gallery.model.AlbumArtwork;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Service
public class AlbumService {

    private final AlbumMapper albumMapper;
    private final AlbumArtworkMapper albumArtworkMapper;
    private final ArtworkMapper artworkMapper;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;

    public AlbumService(AlbumMapper albumMapper,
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

    public Album create(Long ownerId, String title, String description, Long conventionId,
                        Long coverMediaId, String rawVisibility) {
        String visibility = rawVisibility == null ? "PUBLIC" : rawVisibility;
        if (!List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid album visibility");
        }
        if (coverMediaId != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(ownerId, coverMediaId);
        }
        Album a = new Album();
        a.setOwnerUserId(ownerId);
        a.setTitle(safety.sanitizePlainText(title));
        a.setDescription(safety.sanitizeMarkdownText(description));
        a.setConventionId(conventionId);
        a.setCoverMediaId(coverMediaId);
        a.setVisibility(visibility);
        OffsetDateTime now = OffsetDateTime.now();
        a.setCreatedAt(now);
        a.setUpdatedAt(now);
        albumMapper.insert(a);
        return a;
    }

    public List<Album> list(Long ownerUserId, Long conventionId) {
        return albumMapper.selectList(new LambdaQueryWrapper<Album>()
                .eq(Album::getVisibility, "PUBLIC")
                .isNull(Album::getDeletedAt)
                .eq(ownerUserId != null, Album::getOwnerUserId, ownerUserId)
                .eq(conventionId != null, Album::getConventionId, conventionId)
                .orderByDesc(Album::getCreatedAt)
                .last("LIMIT 50"));
    }

    public Map<String, Object> detail(Long id, Long viewerId, String role) {
        Album a = requireExisting(id);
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
        return Map.of("album", a, "artworks", artworks);
    }

    public AlbumArtwork addArtwork(Long id, Long actorId, String actorRole, Long artworkId, Integer sortOrder) {
        Album a = requireOwned(id, actorId);
        Artwork art = artworkMapper.selectById(artworkId);
        if (art == null || art.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        abac.assertCanViewArtwork(actorId, actorRole, art.getAuthorUserId(), art.getVisibility(),
                art.getModerationStatus(), art.getPublishStatus());
        AlbumArtwork existing = albumArtworkMapper.selectOne(new LambdaQueryWrapper<AlbumArtwork>()
                .eq(AlbumArtwork::getAlbumId, a.getId())
                .eq(AlbumArtwork::getArtworkId, art.getId()));
        if (existing != null) {
            return existing;
        }
        AlbumArtwork link = new AlbumArtwork();
        link.setAlbumId(a.getId());
        link.setArtworkId(art.getId());
        link.setSortOrder(sortOrder == null ? 0 : sortOrder);
        link.setCreatedAt(OffsetDateTime.now());
        albumArtworkMapper.insert(link);
        return link;
    }

    public void removeArtwork(Long id, Long artworkId, Long ownerId) {
        requireOwned(id, ownerId);
        albumArtworkMapper.delete(new LambdaQueryWrapper<AlbumArtwork>()
                .eq(AlbumArtwork::getAlbumId, id)
                .eq(AlbumArtwork::getArtworkId, artworkId));
    }

    public void delete(Long id, Long ownerId) {
        Album a = requireOwned(id, ownerId);
        a.setDeletedAt(OffsetDateTime.now());
        a.setUpdatedAt(OffsetDateTime.now());
        albumMapper.updateById(a);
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
}
