package com.fuzstar.backend.prompt.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.prompt.model.CommunityPrompt;
import com.fuzstar.backend.prompt.service.CommunityPromptService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Community Prompts (Non-Commercial Theme Events)")
public class CommunityPromptController {

    private final CommunityPromptService promptService;

    public CommunityPromptController(CommunityPromptService promptService) {
        this.promptService = promptService;
    }

    @GetMapping("/api/v1/prompts")
    @RequireFeature(configKey = "feature.prompts.enabled")
    public ApiResponse<List<CommunityPrompt>> list() {
        return ApiResponse.ok(promptService.list());
    }

    @GetMapping("/api/v1/prompts/{slug}")
    @RequireFeature(configKey = "feature.prompts.enabled")
    @Operation(summary = "Get prompt detail and artworks matching its tag")
    public ApiResponse<Map<String, Object>> detail(@PathVariable String slug) {
        return ApiResponse.ok(promptService.detail(slug));
    }

    @PostMapping("/api/v1/admin/prompts")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<CommunityPrompt> create(@Valid @RequestBody PromptRequest req,
                                               @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(promptService.create(principal.userId(), req.slug(), req.title(),
                req.descriptionMarkdown(), req.tag(), req.coverMediaId(), req.startAt(), req.endAt(), req.status()));
    }

    public record PromptRequest(@NotBlank String slug, @NotBlank String title, String descriptionMarkdown,
                                @NotBlank String tag, Long coverMediaId, OffsetDateTime startAt,
                                OffsetDateTime endAt, String status) {}
}
