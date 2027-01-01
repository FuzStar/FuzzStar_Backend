package com.fuzstar.backend.growth.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.growth.model.CreatorVerification;
import com.fuzstar.backend.growth.service.CreatorVerificationService;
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

import java.util.List;

@RestController
@RequestMapping("/api/v1/verification/creators")
@Tag(name = "Creator Verification Center")
public class CreatorVerificationController {

    private final CreatorVerificationService service;

    public CreatorVerificationController(CreatorVerificationService service) {
        this.service = service;
    }

    @PostMapping("/challenge")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Issue a one-time external bio verification code for artist/maker/UP/photographer verification")
    public ApiResponse<VerificationTicketResponse> issueChallenge(@AuthenticationPrincipal AuthPrincipal principal,
                                                                  @Valid @RequestBody ChallengeRequest req) {
        return ApiResponse.ok(VerificationTicketResponse.from(service.issueChallenge(
                principal.userId(), req.creatorType(), req.externalPlatform(), req.externalProfileUrl())));
    }

    @PostMapping("/{id}/submit")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<VerificationTicketResponse> submitProof(@AuthenticationPrincipal AuthPrincipal principal,
                                                               @PathVariable Long id,
                                                               @Valid @RequestBody SubmitProofRequest req) {
        return ApiResponse.ok(VerificationTicketResponse.from(
                service.submitProof(id, principal.userId(), req.proofMediaIds(), req.portfolioUrls(), req.note())));
    }

    /** Owner-facing verification ticket view: never exposes internal reviewerId, reviewNote, or revokeReason. */
    public record VerificationTicketResponse(Long id,
                                             Long userId,
                                             String creatorType,
                                             String externalPlatform,
                                             String externalProfileUrl,
                                             String challengeCode,
                                             java.time.OffsetDateTime challengeExpiresAt,
                                             List<Long> proofMediaIds,
                                             List<String> portfolioUrls,
                                             String note,
                                             String status,
                                             java.time.OffsetDateTime createdAt,
                                             java.time.OffsetDateTime reviewedAt) {
        public static VerificationTicketResponse from(CreatorVerification v) {
            return new VerificationTicketResponse(v.getId(), v.getUserId(), v.getCreatorType(),
                    v.getExternalPlatform(), v.getExternalProfileUrl(), v.getChallengeCode(),
                    v.getChallengeExpiresAt(), v.getProofMediaIds(), v.getPortfolioUrls(),
                    v.getNote(), v.getStatus(), v.getCreatedAt(), v.getReviewedAt());
        }
    }

    @GetMapping("/users/{userId}/badges")
    public ApiResponse<List<PublicCreatorBadge>> badges(@PathVariable Long userId) {
        return ApiResponse.ok(service.listApprovedBadges(userId).stream()
                .map(PublicCreatorBadge::from)
                .toList());
    }

    public record PublicCreatorBadge(Long id,
                                     Long userId,
                                     String creatorType,
                                     String externalPlatform,
                                     String externalProfileUrl,
                                     String status,
                                     java.time.OffsetDateTime reviewedAt) {
        static PublicCreatorBadge from(CreatorVerification v) {
            return new PublicCreatorBadge(v.getId(), v.getUserId(), v.getCreatorType(),
                    v.getExternalPlatform(), v.getExternalProfileUrl(), v.getStatus(), v.getReviewedAt());
        }
    }

    @GetMapping("/admin/pending")
    @PreAuthorize("@rbac.hasPerm('verification:review')")
    public ApiResponse<List<CreatorVerification>> pending() {
        return ApiResponse.ok(service.listPending());
    }

    @PostMapping("/admin/{id}/review")
    @PreAuthorize("@rbac.hasPerm('verification:review')")
    public ApiResponse<CreatorVerification> review(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long id,
                                                   @Valid @RequestBody ReviewRequest req) {
        return ApiResponse.ok(service.review(id, principal.userId(), req.approve(), req.note()));
    }

    @PostMapping("/admin/{id}/revoke")
    @PreAuthorize("@rbac.hasPerm('verification:review') and hasRole('ADMIN')")
    public ApiResponse<CreatorVerification> revoke(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long id,
                                                   @Valid @RequestBody RevokeRequest req) {
        return ApiResponse.ok(service.revoke(id, principal.userId(), req.reason()));
    }

    public record ChallengeRequest(@NotBlank @Size(max = 32) String creatorType,
                                   @NotBlank @Size(max = 40) String externalPlatform,
                                   @NotBlank @Size(max = 500) String externalProfileUrl) {}
    public record SubmitProofRequest(@Size(max = 10) List<Long> proofMediaIds,
                                     @Size(max = 10) List<@Size(max = 500) String> portfolioUrls,
                                     @Size(max = 1000) String note) {}
    public record ReviewRequest(@NotNull Boolean approve, @Size(max = 500) String note) {}
    public record RevokeRequest(@NotBlank @Size(max = 500) String reason) {}
}
