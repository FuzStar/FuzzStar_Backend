package com.fuzstar.backend.gallery.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.CursorPage;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkFursonaTag;
import com.fuzstar.backend.gallery.service.ArtworkService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/artworks")
@Tag(name = "Gallery & @Fursona Claims")
public class ArtworkController {

    private final ArtworkService artworkService;

    public ArtworkController(ArtworkService artworkService) {
        this.artworkService = artworkService;
    }

    @PostMapping
    @RequireFeature(configKey = "feature.gallery.enabled", penaltyFeature = "CREATE_ARTWORK", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Publish artwork/fursuit photo/con photo (enforces human-created declaration, multi-media & @fursona claims)")
    public ApiResponse<Artwork> create(@Valid @RequestBody CreateArtworkRequest req,
                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(artworkService.create(
                principal.userId(), principal.role(),
                req.kind(), req.title(), req.description(), req.creatorCreditsJson(),
                req.humanCreatedDeclared(), req.conventionId(), req.tags(),
                req.visibility(), req.taggedFursonaIds(), req.mediaIds(),
                req.publishStatus(), req.scheduledPublishAt(), req.licenseCode(), req.noAiTraining()));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get artwork detail with ordered media IDs and approved fursona tags")
    public ApiResponse<Map<String, Object>> getDetail(@PathVariable Long id,
                                                      @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(artworkService.getDetail(id, viewerId, role));
    }

    @PutMapping("/{id}")
    @RequireFeature(configKey = "feature.gallery.enabled", penaltyFeature = "CREATE_ARTWORK", blockWhenMuted = true)
    public ApiResponse<Artwork> update(@PathVariable Long id,
                                       @Valid @RequestBody UpdateArtworkRequest req,
                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(artworkService.update(
                id, principal.userId(),
                req.title(), req.description(), req.creatorCreditsJson(),
                req.tags(), req.visibility()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        artworkService.delete(id, principal.userId(), principal.role());
        return ApiResponse.ok();
    }

    @GetMapping
    @RequireFeature(configKey = "feature.gallery.enabled")
    @Operation(summary = "Cursor-paginated public artworks feed (supports configured recommendation strategy and one-click chronological opt-out)")
    public ApiResponse<CursorPage<Artwork>> feed(@RequestParam(required = false) Long conventionId,
                                                 @RequestParam(required = false) String kind,
                                                 @RequestParam(required = false) Long cursor,
                                                 @RequestParam(defaultValue = "20") int limit,
                                                 @RequestParam(defaultValue = "false") boolean chronological,
                                                 @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        return ApiResponse.ok(artworkService.feed(conventionId, kind, cursor, limit, viewerId, chronological));
    }

    @PostMapping("/claims/{claimId}/review")
    @Operation(summary = "Fursona owner approves or rejects an @fursona tag claim")
    public ApiResponse<ArtworkFursonaTag> reviewClaim(@PathVariable Long claimId,
                                                      @Valid @RequestBody ReviewClaimRequest req,
                                                      @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(artworkService.reviewClaim(claimId, Boolean.TRUE.equals(req.approve()), principal.userId()));
    }

    @GetMapping("/drafts")
    @Operation(summary = "List current user's draft and scheduled artworks")
    public ApiResponse<List<Artwork>> listDrafts(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(artworkService.listDrafts(principal.userId()));
    }

    @PostMapping("/{id}/publish")
    @Operation(summary = "Publish a draft or scheduled artwork immediately")
    public ApiResponse<Artwork> publishNow(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(artworkService.publishNow(id, principal.userId()));
    }

    @PutMapping("/{id}/comments-settings")
    @Operation(summary = "Toggle comments on/off or pin a comment on an artwork")
    public ApiResponse<Artwork> updateCommentSettings(@PathVariable Long id,
                                                      @Valid @RequestBody CommentSettingsRequest req,
                                                      @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(artworkService.updateCommentSettings(
                id, principal.userId(), req.commentsDisabled(), req.pinnedCommentId()));
    }

    public record CreateArtworkRequest(
            String kind,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 10000) String description,
            @Size(max = 4000) String creatorCreditsJson,
            @NotNull Boolean humanCreatedDeclared,
            Long conventionId,
            @Size(max = 20) List<String> tags,
            String visibility,
            @Size(max = 20) List<Long> taggedFursonaIds,
            @Size(max = 30) List<Long> mediaIds,
            String publishStatus,
            OffsetDateTime scheduledPublishAt,
            String licenseCode,
            Boolean noAiTraining
    ) {
        public CreateArtworkRequest(String kind, String title, String description, String creatorCreditsJson,
                                    Boolean humanCreatedDeclared, Long conventionId, List<String> tags,
                                    String visibility, List<Long> taggedFursonaIds, List<Long> mediaIds) {
            this(kind, title, description, creatorCreditsJson, humanCreatedDeclared, conventionId,
                    tags, visibility, taggedFursonaIds, mediaIds, null, null, null, null);
        }
    }

    public record CommentSettingsRequest(Boolean commentsDisabled, Long pinnedCommentId) {}

    public record UpdateArtworkRequest(
            @Size(max = 200) String title,
            @Size(max = 10000) String description,
            @Size(max = 4000) String creatorCreditsJson,
            @Size(max = 20) List<String> tags,
            String visibility
    ) {}

    public record ReviewClaimRequest(@NotNull Boolean approve) {}
}
