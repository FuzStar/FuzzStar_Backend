package com.fuzstar.backend.engagement.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.engagement.model.*;
import com.fuzstar.backend.engagement.service.FursonaCultureService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
    @Operation(summary = "Request a bidirectional fursona relationship")
    public ApiResponse<FursonaRelationship> requestRel(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @Valid @RequestBody RelationshipRequest req) {
        return ApiResponse.ok(service.requestRelationship(
                req.sourceFursonaId(), req.targetFursonaId(), req.relationType(), req.note(), principal.userId()));
    }

    @PostMapping("/relationships/{id}/respond")
    @Operation(summary = "Accept or reject a pending fursona relationship")
    public ApiResponse<FursonaRelationship> respondRel(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long id,
                                                       @RequestParam boolean accept) {
        return ApiResponse.ok(service.respondRelationship(id, principal.userId(), accept));
    }

    @GetMapping("/fursonas/{fursonaId}/relationships")
    public ApiResponse<List<FursonaRelationship>> listRels(@PathVariable Long fursonaId) {
        return ApiResponse.ok(service.listAcceptedRelationships(fursonaId));
    }

    @PostMapping("/gift-art")
    @Operation(summary = "Tag an artwork as gift art for a fursona")
    public ApiResponse<FursonaGiftArt> tagGiftArt(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @Valid @RequestBody GiftArtRequest req) {
        return ApiResponse.ok(service.tagGiftArt(req.artworkId(), req.fursonaId(), principal.userId(), req.note()));
    }

    @PostMapping("/gift-art/{id}/respond")
    @Operation(summary = "Approve or reject gift art inclusion in a fursona gallery")
    public ApiResponse<FursonaGiftArt> respondGiftArt(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long id,
                                                      @RequestParam boolean approve) {
        return ApiResponse.ok(service.respondGiftArt(id, principal.userId(), approve));
    }

    @GetMapping("/fursonas/{fursonaId}/gift-art")
    public ApiResponse<List<FursonaGiftArt>> listGiftArt(@PathVariable Long fursonaId) {
        return ApiResponse.ok(service.listApprovedGiftArts(fursonaId));
    }

    @PutMapping("/artworks/{artworkId}/slides")
    @Operation(summary = "Replace ordered slides and alt-text for a multi-image artwork")
    public ApiResponse<List<ArtworkSlide>> replaceSlides(@PathVariable Long artworkId,
                                                         @RequestBody List<FursonaCultureService.SlideInput> slides) {
        return ApiResponse.ok(service.replaceSlides(artworkId, slides));
    }

    @GetMapping("/artworks/{artworkId}/slides")
    public ApiResponse<List<ArtworkSlide>> listSlides(@PathVariable Long artworkId) {
        return ApiResponse.ok(service.listSlides(artworkId));
    }

    @PostMapping("/makers")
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
    @Operation(summary = "Append a WIP progress step to a fursuit timeline")
    public ApiResponse<FursuitWipStep> addWip(@AuthenticationPrincipal AuthPrincipal principal,
                                              @PathVariable Long fursuitId,
                                              @Valid @RequestBody WipRequest req) {
        return ApiResponse.ok(service.addWipStep(
                fursuitId, req.makerId(), req.stage(), req.note(), req.mediaId(), principal.userId()));
    }

    @GetMapping("/fursuits/{fursuitId}/wip")
    public ApiResponse<List<FursuitWipStep>> listWip(@PathVariable Long fursuitId) {
        return ApiResponse.ok(service.listWipSteps(fursuitId));
    }

    public record RelationshipRequest(@NotNull Long sourceFursonaId, @NotNull Long targetFursonaId,
                                      @NotBlank String relationType, String note) {}
    public record GiftArtRequest(@NotNull Long artworkId, @NotNull Long fursonaId, String note) {}
    public record MakerRequest(@NotBlank String studioName, List<String> styleTags,
                               String statusLight, String externalUrl, String bio) {}
    public record WipRequest(Long makerId, @NotBlank String stage, String note, Long mediaId) {}
}
