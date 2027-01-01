package com.fuzstar.backend.convention.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.convention.model.ConventionCheckin;
import com.fuzstar.backend.convention.service.ConventionService;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/conventions")
@Tag(name = "Conventions (Pure-Info Wiki - No Ticketing)")
public class ConventionController {

    private final ConventionService conventionService;

    public ConventionController(ConventionService conventionService) {
        this.conventionService = conventionService;
    }

    @GetMapping
    @RequireFeature(configKey = "feature.convention.enabled")
    @Operation(summary = "List pure-info convention wiki entries")
    public ApiResponse<List<Convention>> list(@RequestParam(required = false) String city) {
        return ApiResponse.ok(conventionService.list(city));
    }

    @GetMapping("/{slug}")
    @RequireFeature(configKey = "feature.convention.enabled")
    @Operation(summary = "Standalone pure-info convention wiki detail page (zero ticketing)")
    public ApiResponse<Convention> getBySlug(@PathVariable String slug) {
        return ApiResponse.ok(conventionService.getBySlug(slug));
    }

    @PostMapping
    @PreAuthorize("@rbac.hasPerm('convention:review')")
    @Operation(summary = "Create a pure-info convention wiki page (no ticketing fields)")
    public ApiResponse<Convention> create(@Valid @RequestBody CreateConventionRequest req,
                                          @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(conventionService.create(
                principal.userId(), req.slug(), req.name(), req.city(), req.venueName(),
                req.startDate(), req.endDate(), req.summary(), req.detailMarkdown(),
                req.coverMediaId(), req.officialInfoUrl()));
    }

    @PostMapping("/{slug}/checkin")
    @RequireFeature(configKey = "feature.convention.enabled", penaltyFeature = "CONVENTION_CHECKIN", blockWhenMuted = true)
    @Operation(summary = "Check in to a convention (INTERESTED / ATTENDED / FURSUITING)")
    public ApiResponse<ConventionCheckin> checkin(@PathVariable String slug,
                                                  @Valid @RequestBody CheckinRequest req,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(conventionService.checkin(
                slug, principal.userId(), req.fursonaId(), req.checkinType(), req.note()));
    }

    @DeleteMapping("/{slug}/checkin")
    public ApiResponse<Void> removeCheckin(@PathVariable String slug, @AuthenticationPrincipal AuthPrincipal principal) {
        conventionService.removeCheckin(slug, principal.userId());
        return ApiResponse.ok();
    }

    @GetMapping("/{slug}/checkins")
    public ApiResponse<Map<String, Object>> listCheckins(@PathVariable String slug,
                                                         @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(conventionService.listCheckins(slug, viewerId, role));
    }

    @GetMapping("/{slug}/artworks")
    @Operation(summary = "List approved public photos/artworks linked to this convention")
    public ApiResponse<List<Artwork>> listArtworks(@PathVariable String slug) {
        return ApiResponse.ok(conventionService.listArtworks(slug));
    }

    public record CreateConventionRequest(
            @NotBlank String slug,
            @NotBlank String name,
            @NotBlank String city,
            String venueName,
            @NotNull LocalDate startDate,
            @NotNull LocalDate endDate,
            String summary,
            String detailMarkdown,
            Long coverMediaId,
            String officialInfoUrl
    ) {}

    public record CheckinRequest(Long fursonaId, String checkinType, @Size(max = 500) String note) {}
}
