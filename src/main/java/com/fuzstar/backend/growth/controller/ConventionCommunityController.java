package com.fuzstar.backend.growth.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.growth.model.ConventionOrganizerClaim;
import com.fuzstar.backend.growth.model.ConventionSubmission;
import com.fuzstar.backend.growth.service.ConventionCommunityService;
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

@RestController
@RequestMapping("/api/v1/conventions/community")
@Tag(name = "Conventions - Community Submissions & Organizer Claims")
public class ConventionCommunityController {

    private final ConventionCommunityService service;

    public ConventionCommunityController(ConventionCommunityService service) {
        this.service = service;
    }

    @PostMapping("/submissions")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Submit a new convention wiki entry or correction with official source proof")
    public ApiResponse<ConventionSubmission> submit(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @Valid @RequestBody SubmissionRequest req) {
        return ApiResponse.ok(service.submit(
                principal.userId(), req.submissionType(), req.targetConventionId(), req.slug(),
                req.name(), req.city(), req.venue(), req.startDate(), req.endDate(),
                req.websiteUrl(), req.sourceProofUrl(), req.description()));
    }

    @GetMapping("/submissions/pending")
    @PreAuthorize("@rbac.hasPerm('convention:review')")
    public ApiResponse<List<ConventionSubmission>> pending() {
        return ApiResponse.ok(service.listPendingSubmissions());
    }

    @PostMapping("/submissions/{id}/review")
    @PreAuthorize("@rbac.hasPerm('convention:review')")
    public ApiResponse<ConventionSubmission> review(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long id,
                                                    @Valid @RequestBody ReviewRequest req) {
        return ApiResponse.ok(service.reviewSubmission(id, principal.userId(), req.approve(), req.note()));
    }

    @PostMapping("/{conventionId}/claims")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Issue a one-time challenge code for official convention organizer claim")
    public ApiResponse<ConventionOrganizerClaim> issueClaim(@AuthenticationPrincipal AuthPrincipal principal,
                                                            @PathVariable Long conventionId,
                                                            @Valid @RequestBody ClaimRequest req) {
        return ApiResponse.ok(service.issueClaim(conventionId, principal.userId(), req.officialPlatform(), req.officialProfileUrl()));
    }

    @PostMapping("/claims/{claimId}/submit")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<ConventionOrganizerClaim> submitClaim(@AuthenticationPrincipal AuthPrincipal principal,
                                                             @PathVariable Long claimId) {
        return ApiResponse.ok(service.submitClaim(claimId, principal.userId()));
    }

    @PostMapping("/claims/{claimId}/review")
    @PreAuthorize("@rbac.hasPerm('convention:review')")
    public ApiResponse<ConventionOrganizerClaim> reviewClaim(@AuthenticationPrincipal AuthPrincipal principal,
                                                             @PathVariable Long claimId,
                                                             @Valid @RequestBody ReviewRequest req) {
        return ApiResponse.ok(service.reviewClaim(claimId, principal.userId(), req.approve(), req.note()));
    }

    public record SubmissionRequest(@NotBlank @Size(max = 24) String submissionType,
                                    Long targetConventionId,
                                    @Size(max = 80) String slug,
                                    @NotBlank @Size(max = 160) String name,
                                    @Size(max = 80) String city,
                                    @Size(max = 200) String venue,
                                    LocalDate startDate,
                                    LocalDate endDate,
                                    @Size(max = 300) String websiteUrl,
                                    @NotBlank @Size(max = 500) String sourceProofUrl,
                                    @Size(max = 2000) String description) {}
    public record ClaimRequest(@NotBlank @Size(max = 40) String officialPlatform,
                               @NotBlank @Size(max = 500) String officialProfileUrl) {}
    public record ReviewRequest(@NotNull Boolean approve, @Size(max = 500) String note) {}
}
