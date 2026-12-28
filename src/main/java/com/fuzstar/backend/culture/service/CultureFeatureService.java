package com.fuzstar.backend.culture.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursonaRefHotspotMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.FursonaRefHotspot;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.gallery.mapper.ArtworkFursuitTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkFursuitTag;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class CultureFeatureService {

    private final ArtworkMapper artworkMapper;
    private final ArtworkFursuitTagMapper fursuitTagMapper;
    private final FursuitMapper fursuitMapper;
    private final FursonaMapper fursonaMapper;
    private final FursonaRefHotspotMapper hotspotMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;
    private final AbacPolicyEngine abac;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;
    @Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;

    public CultureFeatureService(ArtworkMapper artworkMapper,
                                 ArtworkFursuitTagMapper fursuitTagMapper,
                                 FursuitMapper fursuitMapper,
                                 FursonaMapper fursonaMapper,
                                 FursonaRefHotspotMapper hotspotMapper,
                                 UserMapper userMapper,
                                 NotificationService notificationService,
                                 AbacPolicyEngine abac) {
        this.artworkMapper = artworkMapper;
        this.fursuitTagMapper = fursuitTagMapper;
        this.fursuitMapper = fursuitMapper;
        this.fursonaMapper = fursonaMapper;
        this.hotspotMapper = hotspotMapper;
        this.userMapper = userMapper;
        this.notificationService = notificationService;
        this.abac = abac;
    }

    public ArtworkFursuitTag tagFursuit(Long artworkId, Long actorId, String actorRole, Long fursuitId) {
        Artwork artwork = artworkMapper.selectById(artworkId);
        if (artwork == null || artwork.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        abac.assertCanViewArtwork(actorId, actorRole, artwork.getAuthorUserId(),
                artwork.getVisibility(), artwork.getModerationStatus(), artwork.getPublishStatus());
        Fursuit suit = fursuitMapper.selectById(fursuitId);
        if (suit == null || suit.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        if ("PRIVATE".equals(suit.getVisibility()) || "FOLLOWERS_ONLY".equals(suit.getVisibility())) {
            abac.assertCanView(actorId, actorRole, suit.getOwnerUserId(), suit.getVisibility(), "APPROVED");
        }
        abac.assertNotBlocked(actorId, suit.getOwnerUserId());

        ArtworkFursuitTag existing = fursuitTagMapper.selectOne(new LambdaQueryWrapper<ArtworkFursuitTag>()
                .eq(ArtworkFursuitTag::getArtworkId, artworkId)
                .eq(ArtworkFursuitTag::getFursuitId, fursuitId));
        if (existing != null) {
            return existing;
        }

        boolean selfOwned = actorId.equals(suit.getOwnerUserId());
        OffsetDateTime now = OffsetDateTime.now();
        ArtworkFursuitTag tag = new ArtworkFursuitTag();
        tag.setArtworkId(artworkId);
        tag.setFursuitId(fursuitId);
        tag.setTaggedByUserId(actorId);
        tag.setClaimStatus(selfOwned ? "APPROVED" : "PENDING");
        tag.setCreatedAt(now);
        if (selfOwned) tag.setReviewedAt(now);
        fursuitTagMapper.insert(tag);

        if (!selfOwned) {
            notificationService.notifyUser(suit.getOwnerUserId(), actorId,
                    "FURSUIT_TAG_REQUEST", "ARTWORK_FURSUIT_TAG", tag.getId(),
                    Map.of("artworkId", artworkId, "fursuitId", fursuitId, "fursuitName", suit.getName()));
        }
        return tag;
    }

    public ArtworkFursuitTag reviewFursuitTag(Long tagId, Long actorId, boolean approve) {
        ArtworkFursuitTag tag = fursuitTagMapper.selectById(tagId);
        if (tag == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit tag not found");
        }
        if (!"PENDING".equals(tag.getClaimStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Fursuit tag has already been reviewed");
        }
        Fursuit suit = fursuitMapper.selectById(tag.getFursuitId());
        if (suit == null || !suit.getOwnerUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only fursuit owner can review this claim");
        }
        tag.setClaimStatus(approve ? "APPROVED" : "REJECTED");
        tag.setReviewedAt(OffsetDateTime.now());
        fursuitTagMapper.updateById(tag);
        if (approve) {
            notificationService.notifyUser(tag.getTaggedByUserId(), actorId,
                    "FURSUIT_TAG_APPROVED", "ARTWORK", tag.getArtworkId(),
                    Map.of("fursuitId", suit.getId(), "fursuitName", suit.getName()));
        }
        return tag;
    }

    public List<Artwork> listTaggedArtworks(Long fursuitId, Long viewerId, String role) {
        Fursuit suit = fursuitMapper.selectById(fursuitId);
        if (suit == null || suit.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        if ("PRIVATE".equals(suit.getVisibility()) || "FOLLOWERS_ONLY".equals(suit.getVisibility())) {
            abac.assertCanView(viewerId, role, suit.getOwnerUserId(), suit.getVisibility(), "APPROVED");
        }
        List<Long> artworkIds = fursuitTagMapper.selectList(new LambdaQueryWrapper<ArtworkFursuitTag>()
                        .eq(ArtworkFursuitTag::getFursuitId, fursuitId)
                        .eq(ArtworkFursuitTag::getClaimStatus, "APPROVED")
                        .orderByDesc(ArtworkFursuitTag::getReviewedAt)
                        .last("LIMIT 50"))
                .stream().map(ArtworkFursuitTag::getArtworkId).distinct().toList();
        if (artworkIds.isEmpty()) {
            return List.of();
        }
        return artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .in(Artwork::getId, artworkIds)
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getId));
    }

    public FursonaRefHotspot addHotspot(Long fursonaId, Long actorId, Long mediaId,
                                        String label, String note, String colorHex,
                                        double posX, double posY, Integer sortOrder) {
        Fursona f = fursonaMapper.selectById(fursonaId);
        if (f == null || f.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        if (!f.getOwnerUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this fursona");
        }
        if (!Double.isFinite(posX) || !Double.isFinite(posY)
                || posX < 0 || posX > 1 || posY < 0 || posY > 1) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Hotspot coordinates must be in [0, 1]");
        }
        if (colorHex != null && !colorHex.isBlank() && !colorHex.trim().matches("^#[0-9A-Fa-f]{6}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "colorHex must be #RRGGBB");
        }
        if (mediaId != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(actorId, mediaId);
        }
        FursonaRefHotspot h = new FursonaRefHotspot();
        h.setFursonaId(fursonaId);
        h.setMediaId(mediaId);
        String cleanLabel = label.trim();
        String cleanNote = note == null ? "" : note.trim();
        if (safety != null) {
            cleanLabel = safety.sanitizePlainText(cleanLabel);
            cleanNote = safety.sanitizePlainText(cleanNote);
        }
        h.setLabel(cleanLabel);
        h.setNote(cleanNote);
        h.setColorHex(colorHex == null ? "" : colorHex.trim().toUpperCase());
        h.setPosX(posX);
        h.setPosY(posY);
        h.setSortOrder(sortOrder == null ? 0 : sortOrder);
        h.setCreatedAt(OffsetDateTime.now());
        hotspotMapper.insert(h);
        return h;
    }

    public List<FursonaRefHotspot> listHotspots(Long fursonaId, Long mediaId, Long viewerId, String role) {
        Fursona f = fursonaMapper.selectById(fursonaId);
        if (f == null || f.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        abac.assertCanView(viewerId, role, f.getOwnerUserId(), f.getVisibility(), "APPROVED");
        return hotspotMapper.selectList(new LambdaQueryWrapper<FursonaRefHotspot>()
                .eq(FursonaRefHotspot::getFursonaId, fursonaId)
                .eq(mediaId != null, FursonaRefHotspot::getMediaId, mediaId)
                .orderByAsc(FursonaRefHotspot::getSortOrder));
    }

    public void deleteHotspot(Long fursonaId, Long hotspotId, Long actorId) {
        Fursona f = fursonaMapper.selectById(fursonaId);
        if (f == null || !f.getOwnerUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this fursona");
        }
        hotspotMapper.delete(new LambdaQueryWrapper<FursonaRefHotspot>()
                .eq(FursonaRefHotspot::getId, hotspotId)
                .eq(FursonaRefHotspot::getFursonaId, fursonaId));
    }

    public Map<String, Object> exportDossier(Long id, Long viewerId, String role) {
        Fursona f = fursonaMapper.selectById(id);
        if (f == null || f.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        abac.assertCanView(viewerId, role, f.getOwnerUserId(), f.getVisibility(), "APPROVED");

        List<FursonaRefHotspot> hotspots = hotspotMapper.selectList(new LambdaQueryWrapper<FursonaRefHotspot>()
                .eq(FursonaRefHotspot::getFursonaId, id)
                .orderByAsc(FursonaRefHotspot::getSortOrder));
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("@context", "https://schema.org");
        doc.put("@type", "CreativeWork");
        doc.put("format", "fuzzstar-fursona-dossier-v1");
        doc.put("exportedAt", OffsetDateTime.now().toString());
        doc.put("fursona", f);
        doc.put("hotspots", hotspots);
        return doc;
    }

    public List<Map<String, Object>> listCreators(String role, String region, String statusBadge, int limit) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .eq(User::getStatus, "ACTIVE")
                .eq(User::getCreatorDirectoryListed, true)
                .isNull(User::getDeletedAt)
                .eq(region != null && !region.isBlank(), User::getRegion, region)
                .eq(statusBadge != null && !statusBadge.isBlank(), User::getCreatorStatusBadge, statusBadge)
                .orderByDesc(User::getUpdatedAt)
                .last("LIMIT " + safeLimit));
        if (role != null && !role.isBlank()) {
            String target = role.trim().toUpperCase();
            users = users.stream()
                    .filter(u -> u.getCreatorRoles() != null && u.getCreatorRoles().contains(target))
                    .toList();
        }
        return users.stream().map(u -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", u.getId());
            m.put("username", u.getUsername());
            m.put("nickname", u.getNickname());
            m.put("avatarMediaId", u.getAvatarMediaId());
            m.put("region", u.getRegion() == null ? "" : u.getRegion());
            m.put("creatorRoles", u.getCreatorRoles() == null ? List.of() : u.getCreatorRoles());
            m.put("creatorStatusBadge", u.getCreatorStatusBadge() == null ? "NONE" : u.getCreatorStatusBadge());
            m.put("bio", u.getBio() == null ? "" : u.getBio());
            m.put("externalLinks", u.getExternalLinks() == null ? "[]" : u.getExternalLinks());
            return m;
        }).toList();
    }
}
