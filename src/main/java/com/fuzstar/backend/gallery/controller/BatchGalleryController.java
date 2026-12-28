package com.fuzstar.backend.gallery.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.service.BatchGalleryService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/artworks")
@Tag(name = "Batch Gallery & Album Import")
public class BatchGalleryController {

    private final BatchGalleryService batchGalleryService;

    public BatchGalleryController(BatchGalleryService batchGalleryService) {
        this.batchGalleryService = batchGalleryService;
    }

    @PostMapping("/batch-import")
    @RequireFeature(configKey = "feature.batch_import.enabled", penaltyFeature = "CREATE_ARTWORK", blockWhenMuted = true)
    @Operation(summary = "Batch import uploaded mediaIds into artworks, optional album, and bulk fursona/fursuit tags")
    public ApiResponse<List<Artwork>> batchImport(@Valid @RequestBody BatchImportRequest req,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(batchGalleryService.batchImport(
                principal.userId(), principal.role(),
                req.mediaIds(), req.albumId(), req.conventionId(),
                req.kind(), req.titlePrefix(), req.description(),
                req.tags(), req.licenseCode(), req.noAiTraining(),
                req.humanCreatedDeclared(),
                req.taggedFursonaIds(), req.taggedFursuitIds()));
    }

    public record BatchImportRequest(
            @NotEmpty List<Long> mediaIds,
            Long albumId,
            Long conventionId,
            String kind,
            String titlePrefix,
            String description,
            List<String> tags,
            String licenseCode,
            Boolean noAiTraining,
            @NotNull Boolean humanCreatedDeclared,
            List<Long> taggedFursonaIds,
            List<Long> taggedFursuitIds
    ) {}
}
