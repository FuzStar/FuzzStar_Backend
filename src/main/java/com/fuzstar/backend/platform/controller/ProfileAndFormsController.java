package com.fuzstar.backend.platform.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.platform.model.FursonaAltForm;
import com.fuzstar.backend.platform.model.UserProfileShowcase;
import com.fuzstar.backend.platform.service.ProfileAndFormsService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/profile-showcase")
@Tag(name = "Profile Showcase & Fursona Alternate Forms")
public class ProfileAndFormsController {

    private final ProfileAndFormsService service;

    public ProfileAndFormsController(ProfileAndFormsService service) {
        this.service = service;
    }

    @PostMapping("/fursonas/{fursonaId}/forms")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Add an alternate form / outfit tab to a fursona")
    public ApiResponse<FursonaAltForm> addForm(@AuthenticationPrincipal AuthPrincipal principal,
                                               @PathVariable Long fursonaId,
                                               @Valid @RequestBody FormRequest req) {
        return ApiResponse.ok(service.addForm(principal.userId(), fursonaId,
                req.formName(), req.description(), req.refMediaId(), req.sortOrder()));
    }

    @GetMapping("/fursonas/{fursonaId}/forms")
    public ApiResponse<List<FursonaAltForm>> listForms(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long fursonaId) {
        Long viewerId = principal == null ? null : principal.userId();
        String viewerRole = principal == null ? null : principal.role();
        return ApiResponse.ok(service.listForms(viewerId, viewerRole, fursonaId));
    }

    @PutMapping("/me")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Update current user's profile showcase (pinned artworks, badges, accent color)")
    public ApiResponse<UserProfileShowcase> updateMyShowcase(@AuthenticationPrincipal AuthPrincipal principal,
                                                             @Valid @RequestBody ShowcaseRequest req) {
        return ApiResponse.ok(service.updateMyShowcase(principal.userId(), req.featuredFursonaId(),
                req.pinnedArtworkIds(), req.pinnedBadgeCodes(), req.bannerMediaId(), req.themeAccentHex()));
    }

    @GetMapping("/users/{userId}")
    public ApiResponse<UserProfileShowcase> getShowcase(@PathVariable Long userId,
                                                        @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String viewerRole = principal == null ? null : principal.role();
        return ApiResponse.ok(service.getShowcase(userId, viewerId, viewerRole));
    }

    public record FormRequest(@NotBlank @Size(max = 100) String formName,
                              @Size(max = 1000) String description,
                              Long refMediaId,
                              int sortOrder) {}
    public record ShowcaseRequest(Long featuredFursonaId,
                                  @Size(max = 6) List<Long> pinnedArtworkIds,
                                  @Size(max = 10) List<@Size(max = 48) String> pinnedBadgeCodes,
                                  Long bannerMediaId,
                                  @Size(max = 7) String themeAccentHex) {}
}
