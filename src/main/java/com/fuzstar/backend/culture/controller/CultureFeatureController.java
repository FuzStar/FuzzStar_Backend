package com.fuzstar.backend.culture.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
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
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Culture Features (Fursuit Tagging, Ref Hotspots, Creator Directory)")
public class CultureFeatureController {

    private final ArtworkMapper artworkMapper;
    private final ArtworkFursuitTagMapper fursuitTagMapper;
    private final FursuitMapper fursuitMapper;
    private final FursonaMapper fursonaMapper;
    private final FursonaRefHotspotMapper hotspotMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;
    private final AbacPolicyEngine abac;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;

    public CultureFeatureController(ArtworkMapper artworkMapper,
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

    @PostMapping("/api/v1/artworks/{artworkId}/fursuit-tags")
    @Operation(summary = "Tag a fursuit on an artwork (auto-approved if owner, otherwise pending fursuit owner claim)")
    public ApiResponse<ArtworkFursuitTag> tagFursuit(@PathVariable Long artworkId,
                                                     @Valid @RequestBody TagFursuitRequest req,
                                                     @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork artwork = artworkMapper.selectById(artworkId);
        if (artwork == null || artwork.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        abac.assertCanViewArtwork(principal.userId(), principal.role(), artwork.getAuthorUserId(),
                artwork.getVisibility(), artwork.getModerationStatus(), artwork.getPublishStatus());
        Fursuit suit = fursuitMapper.selectById(req.fursuitId());
        if (suit == null || suit.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        if ("PRIVATE".equals(suit.getVisibility()) || "FOLLOWERS_ONLY".equals(suit.getVisibility())) {
            abac.assertCanView(principal.userId(), principal.role(), suit.getOwnerUserId(), suit.getVisibility(), "APPROVED");
        }
        abac.assertNotBlocked(principal.userId(), suit.getOwnerUserId());

        ArtworkFursuitTag existing = fursuitTagMapper.selectOne(new LambdaQueryWrapper<ArtworkFursuitTag>()
                .eq(ArtworkFursuitTag::getArtworkId, artworkId)
                .eq(ArtworkFursuitTag::getFursuitId, req.fursuitId()));
        if (existing != null) {
            return ApiResponse.ok(existing);
        }

        boolean selfOwned = principal.userId().equals(suit.getOwnerUserId());
        OffsetDateTime now = OffsetDateTime.now();
        ArtworkFursuitTag tag = new ArtworkFursuitTag();
        tag.setArtworkId(artworkId);
        tag.setFursuitId(req.fursuitId());
        tag.setTaggedByUserId(principal.userId());
        tag.setClaimStatus(selfOwned ? "APPROVED" : "PENDING");
        tag.setCreatedAt(now);
        if (selfOwned) tag.setReviewedAt(now);
        fursuitTagMapper.insert(tag);

        if (!selfOwned) {
            notificationService.notifyUser(suit.getOwnerUserId(), principal.userId(),
                    "FURSUIT_TAG_REQUEST", "ARTWORK_FURSUIT_TAG", tag.getId(),
                    Map.of("artworkId", artworkId, "fursuitId", req.fursuitId(), "fursuitName", suit.getName()));
        }
        return ApiResponse.ok(tag);
    }

    @PostMapping("/api/v1/artworks/fursuit-tags/{tagId}/review")
    @Operation(summary = "Fursuit owner approves or rejects a fursuit photo tag claim")
    public ApiResponse<ArtworkFursuitTag> reviewFursuitTag(@PathVariable Long tagId,
                                                           @Valid @RequestBody ReviewClaimBody req,
                                                           @AuthenticationPrincipal AuthPrincipal principal) {
        ArtworkFursuitTag tag = fursuitTagMapper.selectById(tagId);
        if (tag == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit tag not found");
        }
        if (!"PENDING".equals(tag.getClaimStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Fursuit tag has already been reviewed");
        }
        Fursuit suit = fursuitMapper.selectById(tag.getFursuitId());
        if (suit == null || !suit.getOwnerUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only fursuit owner can review this claim");
        }
        tag.setClaimStatus(req.approve() ? "APPROVED" : "REJECTED");
        tag.setReviewedAt(OffsetDateTime.now());
        fursuitTagMapper.updateById(tag);
        if (req.approve()) {
            notificationService.notifyUser(tag.getTaggedByUserId(), principal.userId(),
                    "FURSUIT_TAG_APPROVED", "ARTWORK", tag.getArtworkId(),
                    Map.of("fursuitId", suit.getId(), "fursuitName", suit.getName()));
        }
        return ApiResponse.ok(tag);
    }

    @GetMapping("/api/v1/fursuits/{fursuitId}/tagged-artworks")
    @Operation(summary = "Return-photo wall of approved artworks tagged with a fursuit")
    public ApiResponse<List<Artwork>> listTaggedArtworks(@PathVariable Long fursuitId,
                                                         @AuthenticationPrincipal AuthPrincipal principal) {
        Fursuit suit = fursuitMapper.selectById(fursuitId);
        if (suit == null || suit.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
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
            return ApiResponse.ok(List.of());
        }
        return ApiResponse.ok(artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .in(Artwork::getId, artworkIds)
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getId)));
    }

    @PostMapping("/api/v1/fursonas/{fursonaId}/hotspots")
    @Operation(summary = "Add a reference sheet annotation hotspot (color swatch / detail note)")
    public ApiResponse<FursonaRefHotspot> addHotspot(@PathVariable Long fursonaId,
                                                     @Valid @RequestBody CreateHotspotRequest req,
                                                     @AuthenticationPrincipal AuthPrincipal principal) {
        Fursona f = fursonaMapper.selectById(fursonaId);
        if (f == null || f.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        if (!f.getOwnerUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this fursona");
        }
        if (!Double.isFinite(req.posX()) || !Double.isFinite(req.posY())
                || req.posX() < 0 || req.posX() > 1 || req.posY() < 0 || req.posY() > 1) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Hotspot coordinates must be in [0, 1]");
        }
        if (req.colorHex() != null && !req.colorHex().isBlank()
                && !req.colorHex().trim().matches("^#[0-9A-Fa-f]{6}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "colorHex must be #RRGGBB");
        }
        if (req.mediaId() != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(principal.userId(), req.mediaId());
        }
        FursonaRefHotspot h = new FursonaRefHotspot();
        h.setFursonaId(fursonaId);
        h.setMediaId(req.mediaId());
        String cleanLabel = req.label().trim();
        String cleanNote = req.note() == null ? "" : req.note().trim();
        if (safety != null) {
            cleanLabel = safety.sanitizePlainText(cleanLabel);
            cleanNote = safety.sanitizePlainText(cleanNote);
        }
        h.setLabel(cleanLabel);
        h.setNote(cleanNote);
        h.setColorHex(req.colorHex() == null ? "" : req.colorHex().trim().toUpperCase());
        h.setPosX(req.posX());
        h.setPosY(req.posY());
        h.setSortOrder(req.sortOrder() == null ? 0 : req.sortOrder());
        h.setCreatedAt(OffsetDateTime.now());
        hotspotMapper.insert(h);
        return ApiResponse.ok(h);
    }

    @GetMapping("/api/v1/fursonas/{fursonaId}/hotspots")
    public ApiResponse<List<FursonaRefHotspot>> listHotspots(@PathVariable Long fursonaId,
                                                             @RequestParam(required = false) Long mediaId,
                                                             @AuthenticationPrincipal AuthPrincipal principal) {
        Fursona f = fursonaMapper.selectById(fursonaId);
        if (f == null || f.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanView(viewerId, role, f.getOwnerUserId(), f.getVisibility(), "APPROVED");
        return ApiResponse.ok(hotspotMapper.selectList(new LambdaQueryWrapper<FursonaRefHotspot>()
                .eq(FursonaRefHotspot::getFursonaId, fursonaId)
                .eq(mediaId != null, FursonaRefHotspot::getMediaId, mediaId)
                .orderByAsc(FursonaRefHotspot::getSortOrder)));
    }

    @DeleteMapping("/api/v1/fursonas/{fursonaId}/hotspots/{hotspotId}")
    public ApiResponse<Void> deleteHotspot(@PathVariable Long fursonaId,
                                           @PathVariable Long hotspotId,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        Fursona f = fursonaMapper.selectById(fursonaId);
        if (f == null || !f.getOwnerUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this fursona");
        }
        hotspotMapper.delete(new LambdaQueryWrapper<FursonaRefHotspot>()
                .eq(FursonaRefHotspot::getId, hotspotId)
                .eq(FursonaRefHotspot::getFursonaId, fursonaId));
        return ApiResponse.ok();
    }

    @GetMapping("/api/v1/fursonas/{id}/dossier-export")
    @Operation(summary = "Export portable JSON-LD fursona character dossier (profile + hotspots)")
    public ApiResponse<Map<String, Object>> exportDossier(@PathVariable Long id,
                                                          @AuthenticationPrincipal AuthPrincipal principal) {
        Fursona f = fursonaMapper.selectById(id);
        if (f == null || f.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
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
        return ApiResponse.ok(doc);
    }

    @GetMapping("/api/v1/creators")
    @RequireFeature(configKey = "feature.creator_directory.enabled")
    @Operation(summary = "Non-commercial creator directory (no pricing, commissions escrow, or payments)")
    public ApiResponse<List<Map<String, Object>>> listCreators(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String statusBadge,
            @RequestParam(defaultValue = "30") int limit) {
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
        List<Map<String, Object>> result = users.stream().map(u -> {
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
        return ApiResponse.ok(result);
    }

    public record TagFursuitRequest(@NotNull Long fursuitId) {}
    public record ReviewClaimBody(@NotNull Boolean approve) {}
    public record CreateHotspotRequest(
            Long mediaId,
            @NotBlank @Size(max = 100) String label,
            @Size(max = 1000) String note,
            String colorHex,
            @NotNull Double posX,
            @NotNull Double posY,
            Integer sortOrder
    ) {}
}
