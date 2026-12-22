package com.fuzstar.backend.taxonomy.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.taxonomy.model.SpeciesNode;
import com.fuzstar.backend.taxonomy.model.TagAlias;
import com.fuzstar.backend.taxonomy.service.TaxonomyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Tag(name = "Species Taxonomy & Tag Aliases")
public class TaxonomyController {

    private final TaxonomyService taxonomyService;

    public TaxonomyController(TaxonomyService taxonomyService) {
        this.taxonomyService = taxonomyService;
    }

    @GetMapping("/api/v1/taxonomy/species")
    @Operation(summary = "List enabled species taxonomy tree nodes")
    public ApiResponse<List<SpeciesNode>> listSpecies() {
        return ApiResponse.ok(taxonomyService.listSpecies(false));
    }

    @PostMapping("/api/v1/admin/taxonomy/species")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create a species taxonomy node")
    public ApiResponse<SpeciesNode> createSpecies(@Valid @RequestBody CreateSpeciesRequest req) {
        return ApiResponse.ok(taxonomyService.createSpecies(
                req.slug(), req.name(), req.parentId(), req.aliases(), req.description()));
    }

    @GetMapping("/api/v1/taxonomy/tag-aliases")
    @Operation(summary = "List configured tag synonym/alias mappings")
    public ApiResponse<List<TagAlias>> listAliases() {
        return ApiResponse.ok(taxonomyService.listAliases());
    }

    @PostMapping("/api/v1/admin/taxonomy/tag-aliases")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    @Operation(summary = "Create or update a tag alias mapping")
    public ApiResponse<TagAlias> upsertAlias(@Valid @RequestBody UpsertAliasRequest req) {
        return ApiResponse.ok(taxonomyService.upsertAlias(req.alias(), req.canonicalTag()));
    }

    @PostMapping("/api/v1/taxonomy/normalize")
    @Operation(summary = "Normalize tag list via configured aliases")
    public ApiResponse<List<String>> normalize(@RequestBody List<String> tags) {
        return ApiResponse.ok(taxonomyService.normalizeTags(tags));
    }

    public record CreateSpeciesRequest(
            @NotBlank String slug,
            @NotBlank String name,
            Long parentId,
            List<String> aliases,
            String description
    ) {}

    public record UpsertAliasRequest(
            @NotBlank String alias,
            @NotBlank String canonicalTag
    ) {}
}
