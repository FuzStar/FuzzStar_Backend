package com.fuzstar.backend.moderation.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.moderation.model.ContentAppeal;
import com.fuzstar.backend.moderation.service.ContentAppealService;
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
@Tag(name = "Content Moderation Appeals")
public class ContentAppealController {

    private final ContentAppealService contentAppealService;

    public ContentAppealController(ContentAppealService contentAppealService) {
        this.contentAppealService = contentAppealService;
    }

    @PostMapping("/api/v1/appeals/content")
    @RequireFeature(configKey = "feature.content_appeal.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Submit a content moderation appeal with optional original-work proof mediaIds")
    public ApiResponse<ContentAppeal> submit(@Valid @RequestBody SubmitAppealRequest req,
                                             @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(contentAppealService.submit(
                principal.userId(), req.targetType(), req.targetId(), req.reason(), req.proofMediaIds()));
    }

    @GetMapping("/api/v1/appeals/content/mine")
    public ApiResponse<List<ContentAppeal>> listMine(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(contentAppealService.listMine(principal.userId()));
    }

    @GetMapping("/api/v1/admin/appeals/content")
    @PreAuthorize("@rbac.hasPerm('moderation:review')")
    public ApiResponse<List<ContentAppeal>> listForAdmin(@RequestParam(defaultValue = "PENDING") String status) {
        return ApiResponse.ok(contentAppealService.listForAdmin(status));
    }

    @PostMapping("/api/v1/admin/appeals/content/{id}/review")
    @PreAuthorize("@rbac.hasPerm('moderation:review')")
    public ApiResponse<ContentAppeal> review(@PathVariable Long id,
                                             @Valid @RequestBody ReviewAppealRequest req,
                                             @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(contentAppealService.review(
                id, Boolean.TRUE.equals(req.approve()), req.note(), principal.userId()));
    }

    public record SubmitAppealRequest(
            @NotBlank @Size(max = 32) String targetType,
            @NotNull Long targetId,
            @NotBlank @Size(max = 2000) String reason,
            @Size(max = 10) List<Long> proofMediaIds
    ) {}

    public record ReviewAppealRequest(@NotNull Boolean approve, @Size(max = 2000) String note) {}
}
