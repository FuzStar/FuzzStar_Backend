package com.fuzstar.backend.compliance.approval.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.compliance.approval.model.AdminApprovalRequest;
import com.fuzstar.backend.compliance.approval.service.FourEyesApprovalService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/approvals")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin - Four-Eyes Dual Approval")
public class FourEyesApprovalController {

    private final FourEyesApprovalService approvalService;

    public FourEyesApprovalController(FourEyesApprovalService approvalService) {
        this.approvalService = approvalService;
    }

    @PostMapping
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
    @Operation(summary = "Approve a pending request (must be a different administrator)")
    public ApiResponse<AdminApprovalRequest> approve(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @PathVariable Long id,
                                                     @RequestBody(required = false) ReviewRequest req) {
        return ApiResponse.ok(approvalService.approve(id, principal.userId(), req == null ? "" : req.note()));
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Reject a pending request (must be a different administrator)")
    public ApiResponse<AdminApprovalRequest> reject(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long id,
                                                    @RequestBody(required = false) ReviewRequest req) {
        return ApiResponse.ok(approvalService.reject(id, principal.userId(), req == null ? "" : req.note()));
    }

    public record SubmitApprovalRequest(
            @NotBlank String actionType,
            @NotBlank String targetType,
            @NotBlank String targetId,
            String payloadJson,
            String reason
    ) {}

    public record ReviewRequest(String note) {}
}
