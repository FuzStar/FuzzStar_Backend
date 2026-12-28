package com.fuzstar.backend.fursona.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.FursonaImage;
import com.fuzstar.backend.fursona.model.FursonaRelation;
import com.fuzstar.backend.fursona.model.FursonaRevision;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.fursona.service.FursonaService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Fursonas & Fursuits")
public class FursonaController {

    private final FursonaService fursonaService;

    public FursonaController(FursonaService fursonaService) {
        this.fursonaService = fursonaService;
    }

    @PostMapping("/api/v1/fursonas")
    @RequireFeature(configKey = "feature.fursona.enabled", penaltyFeature = "CREATE_FURSONA", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a fursona character dossier")
    public ApiResponse<Fursona> createFursona(@Valid @RequestBody CreateFursonaRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.createFursona(
                principal.userId(), req.name(), req.species(), req.subSpecies(),
                req.genderLabel(), req.tagline(), req.loreMarkdown(), req.colorPaletteJson(),
                req.tags(), req.visibility(), req.watermarkPolicy(), req.designerCreditJson()));
    }

    @GetMapping("/api/v1/fursonas/{id}")
    @Operation(summary = "Get a fursona dossier by ID")
    public ApiResponse<Fursona> getFursona(@PathVariable Long id,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(fursonaService.getFursona(id, viewerId, role));
    }

    @GetMapping("/api/v1/fursonas")
    @Operation(summary = "List public fursonas (chronological / species filter, no recommendation algorithm)")
    public ApiResponse<List<Fursona>> listFursonas(@RequestParam(required = false) String species,
                                                   @RequestParam(required = false) Long ownerUserId) {
        return ApiResponse.ok(fursonaService.listFursonas(species, ownerUserId));
    }

    @PostMapping("/api/v1/fursuits")
    @RequireFeature(configKey = "feature.fursuit.enabled", penaltyFeature = "CREATE_FURSUIT", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a fursuit archive entry linked to a fursona")
    public ApiResponse<Fursuit> createFursuit(@Valid @RequestBody CreateFursuitRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.createFursuit(
                principal.userId(), req.fursonaId(), req.name(), req.suitType(),
                req.makerCreditJson(), req.debutDate(), req.careNotes(), req.visibility()));
    }

    @GetMapping("/api/v1/fursuits/{id}")
    public ApiResponse<Fursuit> getFursuit(@PathVariable Long id,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(fursonaService.getFursuit(id, viewerId, role));
    }

    @PutMapping("/api/v1/fursonas/{id}")
    @RequireFeature(configKey = "feature.fursona.enabled", penaltyFeature = "CREATE_FURSONA", blockWhenMuted = true)
    @Operation(summary = "Update a fursona and automatically save previous version snapshot")
    public ApiResponse<Fursona> updateFursona(@PathVariable Long id,
                                              @Valid @RequestBody UpdateFursonaRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.updateWithRevision(
                id, principal.userId(), req.name(), req.species(), req.subSpecies(),
                req.genderLabel(), req.tagline(), req.loreMarkdown(), req.colorPaletteJson(),
                req.tags(), req.visibility(), req.watermarkPolicy(), req.designerCreditJson(), req.changeSummary()));
    }

    @DeleteMapping("/api/v1/fursonas/{id}")
    public ApiResponse<Void> deleteFursona(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        fursonaService.softDelete(id, principal.userId());
        return ApiResponse.ok();
    }

    @GetMapping("/api/v1/fursonas/{id}/revisions")
    @Operation(summary = "List fursona revision history snapshots")
    public ApiResponse<List<FursonaRevision>> listRevisions(@PathVariable Long id,
                                                            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.listRevisions(id,
                principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PostMapping("/api/v1/fursonas/{id}/images")
    @RequireFeature(configKey = "feature.fursona.enabled", penaltyFeature = "UPLOAD_MEDIA", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<FursonaImage> addImage(@PathVariable Long id,
                                              @Valid @RequestBody AddFursonaImageRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.addImage(id, principal.userId(), req.mediaId(), req.imageRole(), req.caption(), req.sortOrder()));
    }

    @DeleteMapping("/api/v1/fursonas/{id}/images/{imageId}")
    public ApiResponse<Void> removeImage(@PathVariable Long id,
                                         @PathVariable Long imageId,
                                         @AuthenticationPrincipal AuthPrincipal principal) {
        fursonaService.removeImage(id, imageId, principal.userId());
        return ApiResponse.ok();
    }

    @PostMapping("/api/v1/fursonas/{id}/relations")
    @RequireFeature(configKey = "feature.fursona.enabled", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<FursonaRelation> createRelation(@PathVariable Long id,
                                                       @Valid @RequestBody CreateRelationRequest req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.createRelation(id, req.targetFursonaId(),
                principal.userId(), req.relationType(), req.description()));
    }

    @PostMapping("/api/v1/fursonas/relations/{relationId}/review")
    public ApiResponse<FursonaRelation> reviewRelation(@PathVariable Long relationId,
                                                       @Valid @RequestBody ReviewRelationRequest req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.reviewRelation(relationId, principal.userId(), req.approve()));
    }

    @GetMapping("/api/v1/fursonas/{id}/gallery")
    @Operation(summary = "Aggregated fursona gallery (reference sheets + approved claimed artworks + relations)")
    public ApiResponse<Map<String, Object>> gallery(@PathVariable Long id,
                                                    @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.getGallery(id,
                principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PutMapping("/api/v1/fursuits/{id}")
    @RequireFeature(configKey = "feature.fursuit.enabled", penaltyFeature = "CREATE_FURSUIT", blockWhenMuted = true)
    public ApiResponse<Fursuit> updateFursuit(@PathVariable Long id,
                                              @Valid @RequestBody UpdateFursuitRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.updateFursuit(
                id, principal.userId(), req.fursonaId(), req.name(), req.suitType(),
                req.makerCreditJson(), req.debutDate(), req.careNotes(), req.visibility()));
    }

    @DeleteMapping("/api/v1/fursuits/{id}")
    public ApiResponse<Void> deleteFursuit(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        fursonaService.deleteFursuit(id, principal.userId());
        return ApiResponse.ok();
    }

    public record UpdateFursonaRequest(
            @Size(max = 100) String name, @Size(max = 64) String species, @Size(max = 64) String subSpecies,
            @Size(max = 40) String genderLabel, @Size(max = 200) String tagline, @Size(max = 10000) String loreMarkdown,
            @Size(max = 4000) String colorPaletteJson, @Size(max = 20) List<@Size(max = 32) String> tags,
            @Size(max = 24) String visibility, @Size(max = 24) String watermarkPolicy,
            @Size(max = 4000) String designerCreditJson, @Size(max = 300) String changeSummary
    ) {}

    public record UpdateFursuitRequest(
            Long fursonaId,
            @Size(max = 100) String name,
            @Size(max = 24) String suitType,
            @Size(max = 4000) String makerCreditJson,
            LocalDate debutDate,
            @Size(max = 5000) String careNotes,
            @Size(max = 24) String visibility
    ) {}

    public record AddFursonaImageRequest(@NotNull Long mediaId, @Size(max = 32) String imageRole,
                                         @Size(max = 300) String caption, Integer sortOrder) {}
    public record CreateRelationRequest(@NotNull Long targetFursonaId, @NotBlank @Size(max = 32) String relationType,
                                        @Size(max = 500) String description) {}
    public record ReviewRelationRequest(@NotNull Boolean approve) {}

    public record CreateFursonaRequest(
            @NotBlank String name,
            @NotBlank String species,
            String subSpecies,
            String genderLabel,
            String tagline,
            String loreMarkdown,
            String colorPaletteJson,
            List<String> tags,
            String visibility,
            String watermarkPolicy,
            String designerCreditJson
    ) {}

    public record CreateFursuitRequest(
            Long fursonaId,
            @NotBlank String name,
            String suitType,
            String makerCreditJson,
            LocalDate debutDate,
            String careNotes,
            String visibility
    ) {}
}
