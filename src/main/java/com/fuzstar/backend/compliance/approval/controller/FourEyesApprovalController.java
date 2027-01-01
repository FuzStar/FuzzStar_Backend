package com.fuzstar.backend.compliance.approval.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.compliance.approval.model.AdminApprovalRequest;
import com.fuzstar.backend.compliance.approval.service.FourEyesApprovalService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/approvals")
@PreAuthorize("@rbac.hasPerm('ops:manage')")
@Tag(name = "Admin - Four-Eyes Dual Approval")
public class FourEyesApprovalController {

    private final FourEyesApprovalService approvalService;

    public FourEyesApprovalController(FourEyesApprovalService approvalService) {
        this.approvalService = approvalService;
    }

    @PostMapping
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Submit a high-risk administrative action for four-eyes approval")
    public ApiResponse<AdminApprovalRequest> submit(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @Valid @RequestBody SubmitApprovalRequest req) {
        return ApiResponse.ok(approvalService.submit(
                principal.userId(), req.actionType(), req.targetType(), req.targetId(),
                req.payloadJson(), req.reason()));
    }

    @GetMapping("/pending")
    @Operation(summary = "List pending four-eyes approval requests")
    public ApiResponse<List<AdminApprovalRequest>> listPending() {
        return ApiResponse.ok(approvalService.listPending());
    }

    @PostMapping("/{id}/approve")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Approve a pending request (must be a different administrator)")
    public ApiResponse<AdminApprovalRequest> approve(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @PathVariable Long id,
                                                     @Valid @RequestBody(required = false) ReviewRequest req) {
        return ApiResponse.ok(approvalService.approve(id, principal.userId(), req == null ? "" : req.note()));
    }

    @PostMapping("/{id}/reject")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Reject a pending request (must be a different administrator)")
    public ApiResponse<AdminApprovalRequest> reject(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long id,
                                                    @Valid @RequestBody(required = false) ReviewRequest req) {
        return ApiResponse.ok(approvalService.reject(id, principal.userId(), req == null ? "" : req.note()));
    }

    public record SubmitApprovalRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9_.-]{2,64}$") String actionType,
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9_.-]{2,64}$") String targetType,
            @NotBlank @Size(max = 128) String targetId,
            @Size(max = 10000) String payloadJson,
            @Size(max = 500) String reason
    ) {}

    public record ReviewRequest(@Size(max = 500) String note) {}
}
