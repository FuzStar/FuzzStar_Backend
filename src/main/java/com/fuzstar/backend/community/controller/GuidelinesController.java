package com.fuzstar.backend.community.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.community.model.CommunityGuideline;
import com.fuzstar.backend.community.model.GuidelineAck;
import com.fuzstar.backend.community.service.GuidelinesService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@Tag(name = "Community Guidelines Versioning")
public class GuidelinesController {

    private final GuidelinesService guidelinesService;

    public GuidelinesController(GuidelinesService guidelinesService) {
        this.guidelinesService = guidelinesService;
    }

    @GetMapping("/api/v1/guidelines/current")
    public ApiResponse<Map<String, Object>> current(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(guidelinesService.current(principal == null ? null : principal.userId()));
    }

    @PostMapping("/api/v1/guidelines/{version}/ack")
    public ApiResponse<GuidelineAck> ack(@PathVariable String version,
                                         @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(guidelinesService.ack(version, principal.userId()));
    }

    @PostMapping("/api/v1/admin/guidelines")
    @PreAuthorize("@rbac.hasPerm('guidelines:manage')")
    public ApiResponse<CommunityGuideline> publish(@Valid @RequestBody PublishGuidelineRequest req,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(guidelinesService.publish(req.version(), req.title(), req.contentMarkdown(), principal.userId()));
    }

    public record PublishGuidelineRequest(@NotBlank String version, @NotBlank String title, String contentMarkdown) {}
}
