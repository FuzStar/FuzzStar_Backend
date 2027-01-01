package com.fuzstar.backend.search.synonym.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.search.synonym.model.SearchSynonym;
import com.fuzstar.backend.search.synonym.service.SearchSynonymService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Tag(name = "Search Synonyms & Query Expansion")
public class SearchSynonymController {

    private final SearchSynonymService service;

    public SearchSynonymController(SearchSynonymService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/search/synonyms/expand")
    @Operation(summary = "Expand a fandom search term using configured synonyms")
    public ApiResponse<List<String>> expand(@RequestParam String q) {
        return ApiResponse.ok(service.expandQuery(q));
    }

    @GetMapping("/api/v1/admin/search/synonyms")
    @PreAuthorize("@rbac.hasPerm('taxonomy:manage')")
    @Operation(summary = "Admin: list all search synonyms")
    public ApiResponse<List<SearchSynonym>> listAll() {
        return ApiResponse.ok(service.listAll());
    }

    @PutMapping("/api/v1/admin/search/synonyms")
    @PreAuthorize("@rbac.hasPerm('taxonomy:manage')")
    @Operation(summary = "Admin: create or update a search synonym group")
    public ApiResponse<SearchSynonym> upsert(@Valid @RequestBody SynonymRequest req) {
        return ApiResponse.ok(service.upsert(req.canonicalTerm(), req.aliases(), req.category(), req.enabled()));
    }

    @DeleteMapping("/api/v1/admin/search/synonyms/{id}")
    @PreAuthorize("@rbac.hasPerm('taxonomy:manage')")
    @Operation(summary = "Admin: delete a search synonym group")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok();
    }

    public record SynonymRequest(
            @NotBlank @Size(max = 100) String canonicalTerm,
            @Size(max = 50) List<@Size(max = 100) String> aliases,
            @Size(max = 64) String category,
            Boolean enabled
    ) {}
}
