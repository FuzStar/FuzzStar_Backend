package com.fuzstar.backend.culture.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.culture.service.CultureFeatureService;
import com.fuzstar.backend.fursona.model.FursonaRefHotspot;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkFursuitTag;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Culture Features (Fursuit Tagging, Ref Hotspots, Creator Directory)")
public class CultureFeatureController {

    private final CultureFeatureService service;

    public CultureFeatureController(CultureFeatureService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/artworks/{artworkId}/fursuit-tags")
    @Operation(summary = "Tag a fursuit on an artwork (auto-approved if owner, otherwise pending fursuit owner claim)")
    public ApiResponse<ArtworkFursuitTag> tagFursuit(@PathVariable Long artworkId,
                                                     @Valid @RequestBody TagFursuitRequest req,
                                                     @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.tagFursuit(artworkId, principal.userId(), principal.role(), req.fursuitId()));
    }

    @PostMapping("/api/v1/artworks/fursuit-tags/{tagId}/review")
    @Operation(summary = "Fursuit owner approves or rejects a fursuit photo tag claim")
    public ApiResponse<ArtworkFursuitTag> reviewFursuitTag(@PathVariable Long tagId,
                                                           @Valid @RequestBody ReviewClaimBody req,
                                                           @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.reviewFursuitTag(tagId, principal.userId(), Boolean.TRUE.equals(req.approve())));
    }

    @GetMapping("/api/v1/fursuits/{fursuitId}/tagged-artworks")
    @Operation(summary = "Return-photo wall of approved artworks tagged with a fursuit")
    public ApiResponse<List<Artwork>> listTaggedArtworks(@PathVariable Long fursuitId,
                                                         @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(service.listTaggedArtworks(fursuitId, viewerId, role));
    }

    @PostMapping("/api/v1/fursonas/{fursonaId}/hotspots")
    @Operation(summary = "Add a reference sheet annotation hotspot (color swatch / detail note)")
    public ApiResponse<FursonaRefHotspot> addHotspot(@PathVariable Long fursonaId,
                                                     @Valid @RequestBody CreateHotspotRequest req,
                                                     @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.addHotspot(fursonaId, principal.userId(), req.mediaId(),
                req.label(), req.note(), req.colorHex(), req.posX(), req.posY(), req.sortOrder()));
    }

    @GetMapping("/api/v1/fursonas/{fursonaId}/hotspots")
    public ApiResponse<List<FursonaRefHotspot>> listHotspots(@PathVariable Long fursonaId,
                                                             @RequestParam(required = false) Long mediaId,
                                                             @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(service.listHotspots(fursonaId, mediaId, viewerId, role));
    }

    @DeleteMapping("/api/v1/fursonas/{fursonaId}/hotspots/{hotspotId}")
    public ApiResponse<Void> deleteHotspot(@PathVariable Long fursonaId,
                                           @PathVariable Long hotspotId,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        service.deleteHotspot(fursonaId, hotspotId, principal.userId());
        return ApiResponse.ok();
    }

    @GetMapping("/api/v1/fursonas/{id}/dossier-export")
    @Operation(summary = "Export portable JSON-LD fursona character dossier (profile + hotspots)")
    public ApiResponse<Map<String, Object>> exportDossier(@PathVariable Long id,
                                                          @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(service.exportDossier(id, viewerId, role));
    }

    @GetMapping("/api/v1/creators")
    @RequireFeature(configKey = "feature.creator_directory.enabled")
    @Operation(summary = "Non-commercial creator directory (no pricing, commissions escrow, or payments)")
    public ApiResponse<List<Map<String, Object>>> listCreators(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String statusBadge,
            @RequestParam(defaultValue = "30") int limit) {
        return ApiResponse.ok(service.listCreators(role, region, statusBadge, limit));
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
