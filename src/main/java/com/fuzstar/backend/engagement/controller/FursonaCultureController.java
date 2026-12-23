package com.fuzstar.backend.engagement.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.engagement.model.*;
import com.fuzstar.backend.engagement.service.FursonaCultureService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/engagement/culture")
@Tag(name = "Engagement - Fursona & Fursuit Culture")
public class FursonaCultureController {

    private final FursonaCultureService service;

    public FursonaCultureController(FursonaCultureService service) {
        this.service = service;
    }

    @PostMapping("/relationships")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Request a bidirectional fursona relationship")
    public ApiResponse<FursonaRelationship> requestRel(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @Valid @RequestBody RelationshipRequest req) {
        return ApiResponse.ok(service.requestRelationship(
                req.sourceFursonaId(), req.targetFursonaId(), req.relationType(), req.note(), principal.userId()));
    }

    @PostMapping("/relationships/{id}/respond")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Accept or reject a pending fursona relationship")
    public ApiResponse<FursonaRelationship> respondRel(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long id,
                                                       @RequestParam boolean accept) {
        return ApiResponse.ok(service.respondRelationship(id, principal.userId(), accept));
    }

    @GetMapping("/fursonas/{fursonaId}/relationships")
    public ApiResponse<List<FursonaRelationship>> listRels(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @PathVariable Long fursonaId) {
        return ApiResponse.ok(service.listAcceptedRelationships(
                fursonaId, principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PostMapping("/gift-art")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Tag an artwork as gift art for a fursona")
    public ApiResponse<FursonaGiftArt> tagGiftArt(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @Valid @RequestBody GiftArtRequest req) {
        return ApiResponse.ok(service.tagGiftArt(req.artworkId(), req.fursonaId(), principal.userId(), req.note()));
    }

    @PostMapping("/gift-art/{id}/respond")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Approve or reject gift art inclusion in a fursona gallery")
    public ApiResponse<FursonaGiftArt> respondGiftArt(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long id,
                                                      @RequestParam boolean approve) {
        return ApiResponse.ok(service.respondGiftArt(id, principal.userId(), approve));
    }

    @GetMapping("/fursonas/{fursonaId}/gift-art")
    public ApiResponse<List<FursonaGiftArt>> listGiftArt(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @PathVariable Long fursonaId) {
        return ApiResponse.ok(service.listApprovedGiftArts(
                fursonaId, principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PutMapping("/artworks/{artworkId}/slides")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Replace ordered slides and alt-text for a multi-image artwork")
    public ApiResponse<List<ArtworkSlide>> replaceSlides(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @PathVariable Long artworkId,
                                                         @RequestBody List<FursonaCultureService.SlideInput> slides) {
        return ApiResponse.ok(service.replaceSlides(artworkId, slides, principal.userId(), principal.role()));
    }

    @GetMapping("/artworks/{artworkId}/slides")
    public ApiResponse<List<ArtworkSlide>> listSlides(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long artworkId) {
        return ApiResponse.ok(service.listSlides(
                artworkId, principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PostMapping("/makers")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a non-commercial fursuit maker showcase profile")
    public ApiResponse<FursuitMaker> createMaker(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @Valid @RequestBody MakerRequest req) {
        return ApiResponse.ok(service.createMakerProfile(
                principal.userId(), req.studioName(), req.styleTags(), req.statusLight(), req.externalUrl(), req.bio()));
    }

    @GetMapping("/makers")
    public ApiResponse<List<FursuitMaker>> listMakers() {
        return ApiResponse.ok(service.listMakers());
    }

    @PostMapping("/fursuits/{fursuitId}/wip")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Append a WIP progress step to a fursuit timeline")
    public ApiResponse<FursuitWipStep> addWip(@AuthenticationPrincipal AuthPrincipal principal,
                                              @PathVariable Long fursuitId,
                                              @Valid @RequestBody WipRequest req) {
        return ApiResponse.ok(service.addWipStep(
                fursuitId, req.makerId(), req.stage(), req.note(), req.mediaId(), principal.userId()));
    }

    @GetMapping("/fursuits/{fursuitId}/wip")
    public ApiResponse<List<FursuitWipStep>> listWip(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @PathVariable Long fursuitId) {
        return ApiResponse.ok(service.listWipSteps(
                fursuitId, principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    public record RelationshipRequest(@NotNull Long sourceFursonaId, @NotNull Long targetFursonaId,
                                      @NotBlank @Pattern(regexp = "^(?i)(SIBLING|BEST_FRIEND|PARTNER|MENTOR|SAME_MAKER|LORE_ALLY)$") String relationType,
                                      @Size(max = 200) String note) {}
    public record GiftArtRequest(@NotNull Long artworkId, @NotNull Long fursonaId,
                                 @Size(max = 200) String note) {}
    public record MakerRequest(@NotBlank @Size(max = 120) String studioName,
                               @Size(max = 10) List<@Size(max = 32) String> styleTags,
                               @Pattern(regexp = "^(?i)(SHOWCASE_ONLY|CLOSED|OPEN_INFO)$") String statusLight,
                               @Size(max = 300) String externalUrl,
                               @Size(max = 2000) String bio) {}
    public record WipRequest(Long makerId,
                             @NotBlank @Pattern(regexp = "^(?i)(BASE|FURRING|SHAVING|DETAILS|FINISHED)$") String stage,
                             @Size(max = 2000) String note,
                             Long mediaId) {}
}
