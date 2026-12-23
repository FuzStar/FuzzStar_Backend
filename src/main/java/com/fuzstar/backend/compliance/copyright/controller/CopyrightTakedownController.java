package com.fuzstar.backend.compliance.copyright.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.compliance.copyright.model.CopyrightTakedown;
import com.fuzstar.backend.compliance.copyright.service.CopyrightTakedownService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/compliance/copyright")
@Tag(name = "Compliance - Copyright Takedown")
public class CopyrightTakedownController {

    private final CopyrightTakedownService service;

    public CopyrightTakedownController(CopyrightTakedownService service) {
        this.service = service;
    }

    @PostMapping("/claims")
    @Operation(summary = "Submit a copyright takedown claim")
    public ApiResponse<CopyrightTakedown> submit(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @Valid @RequestBody SubmitClaimRequest req) {
        return ApiResponse.ok(service.submitClaim(
                principal.userId(), req.claimantName(), req.claimantContact(),
                req.targetType(), req.targetId(), req.originalWorkUrl(), req.proofMediaIds(), req.statement()));
    }

    @GetMapping("/claims")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    @Operation(summary = "List copyright takedown claims")
    public ApiResponse<List<CopyrightTakedown>> list(@RequestParam(required = false) String status) {
        return ApiResponse.ok(service.listClaims(status));
    }

    @PostMapping("/claims/{id}/review")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    @Operation(summary = "Approve (apply takedown) or reject a copyright claim")
    public ApiResponse<CopyrightTakedown> review(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long id,
                                                 @Valid @RequestBody ReviewClaimRequest req) {
        return ApiResponse.ok(service.reviewClaim(id, principal.userId(), req.approve(), req.note()));
    }

    @PostMapping("/claims/{id}/counter-notice")
    @Operation(summary = "File a counter-notice against an applied takedown")
    public ApiResponse<CopyrightTakedown> counterNotice(@AuthenticationPrincipal AuthPrincipal principal,
                                                        @PathVariable Long id,
                                                        @Valid @RequestBody CounterNoticeRequest req) {
        return ApiResponse.ok(service.submitCounterNotice(id, principal.userId(), req.statement()));
    }

    @PostMapping("/claims/{id}/restore")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    @Operation(summary = "Restore content after reviewing a counter-notice")
    public ApiResponse<CopyrightTakedown> restore(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long id,
                                                  @RequestBody(required = false) RestoreRequest req) {
        return ApiResponse.ok(service.restoreContent(id, principal.userId(), req == null ? "" : req.note()));
    }

    public record SubmitClaimRequest(
            @NotBlank String claimantName,
            @NotBlank String claimantContact,
            @NotBlank String targetType,
            @NotNull Long targetId,
            String originalWorkUrl,
            List<Long> proofMediaIds,
            @NotBlank String statement
    ) {}

    public record ReviewClaimRequest(boolean approve, String note) {}
    public record CounterNoticeRequest(@NotBlank String statement) {}
    public record RestoreRequest(String note) {}
}
