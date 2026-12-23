package com.fuzstar.backend.prompt.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.prompt.mapper.CommunityPromptMapper;
import com.fuzstar.backend.prompt.model.CommunityPrompt;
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

    private final CommunityPromptMapper promptMapper;
    private final ArtworkMapper artworkMapper;
    private final SensitiveWordSafetyAdapter safety;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;

    public CommunityPromptController(CommunityPromptMapper promptMapper,
                                     ArtworkMapper artworkMapper,
                                     SensitiveWordSafetyAdapter safety) {
        this.promptMapper = promptMapper;
        this.artworkMapper = artworkMapper;
        this.safety = safety;
    }

    @GetMapping("/api/v1/prompts")
    @RequireFeature(configKey = "feature.prompts.enabled")
    public ApiResponse<List<CommunityPrompt>> list() {
        return ApiResponse.ok(promptMapper.selectList(new LambdaQueryWrapper<CommunityPrompt>()
                .eq(CommunityPrompt::getStatus, "PUBLISHED")
                .orderByDesc(CommunityPrompt::getCreatedAt)));
    }

    @GetMapping("/api/v1/prompts/{slug}")
    @RequireFeature(configKey = "feature.prompts.enabled")
    @Operation(summary = "Get prompt detail and artworks matching its tag")
    public ApiResponse<Map<String, Object>> detail(@PathVariable String slug) {
        CommunityPrompt p = promptMapper.selectOne(new LambdaQueryWrapper<CommunityPrompt>()
                .eq(CommunityPrompt::getSlug, slug)
                .eq(CommunityPrompt::getStatus, "PUBLISHED"));
        if (p == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Prompt not found");
        }
        List<Artwork> entries = artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                        .eq(Artwork::getVisibility, "PUBLIC")
                        .eq(Artwork::getModerationStatus, "APPROVED")
                        .eq(Artwork::getPublishStatus, "PUBLISHED")
                        .isNull(Artwork::getDeletedAt)
                        .orderByDesc(Artwork::getPublishedAt)
                        .last("LIMIT 100"))
                .stream()
                .filter(a -> a.getTags() != null && a.getTags().stream().anyMatch(t -> t.equalsIgnoreCase(p.getTag())))
                .toList();
        return ApiResponse.ok(Map.of("prompt", p, "artworks", entries));
    }

    @PostMapping("/api/v1/admin/prompts")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<CommunityPrompt> create(@Valid @RequestBody PromptRequest req,
                                               @AuthenticationPrincipal AuthPrincipal principal) {
        String slug = req.slug().trim().toLowerCase();
        if (!slug.matches("^[a-z0-9][a-z0-9-]{1,62}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid prompt slug");
        }
        if (promptMapper.selectCount(new LambdaQueryWrapper<CommunityPrompt>()
                .eq(CommunityPrompt::getSlug, slug)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "Prompt slug already exists");
        }
        String status = req.status() == null ? "PUBLISHED" : req.status().trim().toUpperCase();
        if (!List.of("DRAFT", "PUBLISHED", "ARCHIVED").contains(status)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid prompt status");
        }
        if (req.startAt() != null && req.endAt() != null && !req.endAt().isAfter(req.startAt())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "endAt must be after startAt");
        }
        String tag = req.tag().trim().toLowerCase();
        if (tag.startsWith("#")) {
            tag = tag.substring(1).trim();
        }
        if (!tag.matches("^[\\p{L}\\p{N}_-]{1,32}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid prompt tag");
        }
        if (req.coverMediaId() != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(principal.userId(), req.coverMediaId());
        }
        CommunityPrompt p = new CommunityPrompt();
        p.setSlug(slug);
        p.setTitle(safety.sanitizePlainText(req.title()));
        p.setDescriptionMarkdown(safety.sanitizeMarkdownText(req.descriptionMarkdown()));
        p.setTag(tag);
        p.setCoverMediaId(req.coverMediaId());
        p.setStartAt(req.startAt());
        p.setEndAt(req.endAt());
        p.setStatus(status);
        p.setCreatedBy(principal.userId());
        OffsetDateTime now = OffsetDateTime.now();
        p.setCreatedAt(now);
        p.setUpdatedAt(now);
        promptMapper.insert(p);
        return ApiResponse.ok(p);
    }

    public record PromptRequest(@NotBlank String slug, @NotBlank String title, String descriptionMarkdown,
                                @NotBlank String tag, Long coverMediaId, OffsetDateTime startAt,
                                OffsetDateTime endAt, String status) {}
}
