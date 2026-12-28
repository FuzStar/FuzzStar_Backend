package com.fuzstar.backend.creator.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.creator.model.ConventionPhotoClaim;
import com.fuzstar.backend.creator.model.CreatorCommissionBoard;
import com.fuzstar.backend.creator.model.CreatorQueueSlot;
import com.fuzstar.backend.creator.model.UserSocialBinding;
import com.fuzstar.backend.creator.service.CommissionBoardService;
import com.fuzstar.backend.creator.service.ConventionPhotoClaimService;
import com.fuzstar.backend.creator.service.ExternalChallengeVerifier;
import com.fuzstar.backend.creator.service.SocialBindingService;
import com.fuzstar.backend.growth.mapper.CreatorVerificationMapper;
import com.fuzstar.backend.growth.model.CreatorVerification;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/creators")
@Tag(name = "Creator Tools (Commission Boards, Photo Claims, Social Bindings)")
public class CreatorToolsController {

    private final CommissionBoardService boardService;
    private final ConventionPhotoClaimService photoClaimService;
    private final SocialBindingService socialBindingService;
    private final ExternalChallengeVerifier challengeVerifier;
    @Autowired(required = false)
    private CreatorVerificationMapper verificationMapper;

    public CreatorToolsController(CommissionBoardService boardService,
                                  ConventionPhotoClaimService photoClaimService,
                                  SocialBindingService socialBindingService,
                                  ExternalChallengeVerifier challengeVerifier) {
        this.boardService = boardService;
        this.photoClaimService = photoClaimService;
        this.socialBindingService = socialBindingService;
        this.challengeVerifier = challengeVerifier;
    }

    @GetMapping("/boards/{userId}")
    @Operation(summary = "Get public info-only commission board and queue slots (no payment data)")
    public ApiResponse<Map<String, Object>> getBoard(@PathVariable Long userId) {
        return ApiResponse.ok(boardService.getPublicBoard(userId));
    }

    @PutMapping("/boards/me")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<CreatorCommissionBoard> upsertBoard(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @RequestBody BoardRequest req) {
        return ApiResponse.ok(boardService.upsertBoard(principal.userId(), req.status(),
                req.headline(), req.turnaroundNote(), req.externalQueueUrl(), req.rulesMarkdown()));
    }

    @PostMapping("/boards/me/slots")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<CreatorQueueSlot> addSlot(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @Valid @RequestBody SlotRequest req) {
        return ApiResponse.ok(boardService.addSlot(principal.userId(), req.slotLabel(),
                req.stage(), req.sortOrder(), req.note()));
    }

    @PatchMapping("/boards/me/slots/{slotId}")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<CreatorQueueSlot> updateSlot(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long slotId,
                                                    @Valid @RequestBody UpdateSlotRequest req) {
        return ApiResponse.ok(boardService.updateSlotStage(principal.userId(), slotId, req.stage(), req.note()));
    }

    @DeleteMapping("/boards/me/slots/{slotId}")
    public ApiResponse<Void> deleteSlot(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long slotId) {
        boardService.deleteSlot(principal.userId(), slotId);
        return ApiResponse.ok();
    }

    @PostMapping("/photo-claims")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<ConventionPhotoClaim> claimPhoto(@AuthenticationPrincipal AuthPrincipal principal,
                                                        @Valid @RequestBody PhotoClaimRequest req) {
        return ApiResponse.ok(photoClaimService.claimPhoto(principal.userId(), req.artworkId(),
                req.conventionId(), req.fursonaId(), req.fursuitId(), req.spotLabel()));
    }

    @GetMapping("/photo-claims/incoming")
    public ApiResponse<List<ConventionPhotoClaim>> incomingClaims(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(photoClaimService.listPendingForPhotographer(principal.userId()));
    }

    @PostMapping("/photo-claims/{id}/review")
    public ApiResponse<ConventionPhotoClaim> reviewPhotoClaim(@AuthenticationPrincipal AuthPrincipal principal,
                                                              @PathVariable Long id,
                                                              @RequestParam boolean approve) {
        return ApiResponse.ok(photoClaimService.reviewClaim(id, principal.userId(), approve));
    }

    @GetMapping("/fursuits/{fursuitId}/claimed-photos")
    public ApiResponse<List<ConventionPhotoClaim>> fursuitClaimedPhotos(@PathVariable Long fursuitId) {
        return ApiResponse.ok(photoClaimService.listApprovedForFursuit(fursuitId));
    }

    @GetMapping("/social-bindings/me")
    public ApiResponse<List<UserSocialBinding>> myBindings(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(socialBindingService.listMine(principal.userId()));
    }

    @PostMapping("/social-bindings")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<UserSocialBinding> bindSocial(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @Valid @RequestBody SocialBindingRequest req) {
        return ApiResponse.ok(socialBindingService.bind(principal.userId(), req.provider(),
                req.externalUid(), req.profileUrl(), req.displayName()));
    }

    @DeleteMapping("/social-bindings/{provider}")
    public ApiResponse<Void> unbindSocial(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable String provider) {
        socialBindingService.unbind(principal.userId(), provider);
        return ApiResponse.ok();
    }

    @PostMapping("/verifications/{id}/auto-verify")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Attempt SSRF-safe automated challenge code verification on creator profile URL")
    public ApiResponse<Map<String, Object>> autoVerify(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long id) {
        if (verificationMapper == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Verification repository unavailable");
        }
        CreatorVerification ticket = verificationMapper.selectById(id);
        if (ticket == null || !principal.userId().equals(ticket.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Verification ticket not found");
        }
        boolean matched = challengeVerifier.verifyCodeOnProfile(ticket.getExternalProfileUrl(), ticket.getChallengeCode());
        return ApiResponse.ok(Map.of("verificationId", id, "matched", matched));
    }

    public record BoardRequest(String status, String headline, String turnaroundNote,
                               String externalQueueUrl, String rulesMarkdown) {}
    public record SlotRequest(@NotBlank @Size(max = 120) String slotLabel, String stage, int sortOrder, String note) {}
    public record UpdateSlotRequest(@NotBlank String stage, String note) {}
    public record PhotoClaimRequest(@NotNull Long artworkId, Long conventionId, Long fursonaId,
                                    Long fursuitId, @Size(max = 120) String spotLabel) {}
    public record SocialBindingRequest(@NotBlank String provider, @NotBlank @Size(max = 128) String externalUid,
                                       @NotBlank @Size(max = 500) String profileUrl, @Size(max = 120) String displayName) {}
}
