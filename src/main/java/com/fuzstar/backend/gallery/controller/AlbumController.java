package com.fuzstar.backend.gallery.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.gallery.model.Album;
import com.fuzstar.backend.gallery.model.AlbumArtwork;
import com.fuzstar.backend.gallery.service.AlbumService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/albums")
@Tag(name = "Albums (Photographer Collections)")
public class AlbumController {

    private final AlbumService albumService;

    public AlbumController(AlbumService albumService) {
        this.albumService = albumService;
    }

    @PostMapping
    @RequireFeature(configKey = "feature.albums.enabled", penaltyFeature = "CREATE_ARTWORK", blockWhenMuted = true)
    @Operation(summary = "Create a photography/artwork album")
    public ApiResponse<Album> create(@Valid @RequestBody AlbumRequest req,
                                     @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(albumService.create(principal.userId(), req.title(), req.description(),
                req.conventionId(), req.coverMediaId(), req.visibility()));
    }

    @GetMapping
    @RequireFeature(configKey = "feature.albums.enabled")
    public ApiResponse<List<Album>> list(@RequestParam(required = false) Long ownerUserId,
                                         @RequestParam(required = false) Long conventionId) {
        return ApiResponse.ok(albumService.list(ownerUserId, conventionId));
    }

    @GetMapping("/{id}")
    @RequireFeature(configKey = "feature.albums.enabled")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long id,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(albumService.detail(id, viewerId, role));
    }

    @PostMapping("/{id}/artworks")
    @RequireFeature(configKey = "feature.albums.enabled", blockWhenMuted = true)
    public ApiResponse<AlbumArtwork> addArtwork(@PathVariable Long id,
                                                @Valid @RequestBody AddArtworkRequest req,
                                                @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(albumService.addArtwork(id, principal.userId(), principal.role(),
                req.artworkId(), req.sortOrder()));
    }

    @DeleteMapping("/{id}/artworks/{artworkId}")
    public ApiResponse<Void> removeArtwork(@PathVariable Long id,
                                           @PathVariable Long artworkId,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        albumService.removeArtwork(id, artworkId, principal.userId());
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        albumService.delete(id, principal.userId());
        return ApiResponse.ok();
    }

    public record AlbumRequest(@NotBlank String title, String description, Long conventionId, Long coverMediaId, String visibility) {}
    public record AddArtworkRequest(@NotNull Long artworkId, Integer sortOrder) {}
}
