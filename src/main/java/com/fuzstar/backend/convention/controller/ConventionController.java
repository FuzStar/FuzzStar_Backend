package com.fuzstar.backend.convention.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/conventions")
@Tag(name = "Conventions (Pure-Info Wiki - No Ticketing)")
public class ConventionController {

    private final ConventionMapper conventionMapper;
    private final SensitiveWordSafetyAdapter safety;

    public ConventionController(ConventionMapper conventionMapper, SensitiveWordSafetyAdapter safety) {
        this.conventionMapper = conventionMapper;
        this.safety = safety;
    }

    @GetMapping
    @RequireFeature(configKey = "feature.convention.enabled")
    @Operation(summary = "List pure-info convention wiki entries")
    public ApiResponse<List<Convention>> list(@RequestParam(required = false) String city) {
        return ApiResponse.ok(conventionMapper.selectList(new LambdaQueryWrapper<Convention>()
                .eq(Convention::getStatus, "PUBLISHED")
                .eq(city != null && !city.isBlank(), Convention::getCity, city)
                .orderByDesc(Convention::getStartDate)));
    }

    @GetMapping("/{slug}")
    @RequireFeature(configKey = "feature.convention.enabled")
    @Operation(summary = "Standalone pure-info convention wiki detail page (zero ticketing)")
    public ApiResponse<Convention> getBySlug(@PathVariable String slug) {
        Convention c = conventionMapper.selectOne(new LambdaQueryWrapper<Convention>()
                .eq(Convention::getSlug, slug));
        if (c == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Convention not found");
        }
        return ApiResponse.ok(c);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    @Operation(summary = "Create a pure-info convention wiki page (no ticketing fields)")
    public ApiResponse<Convention> create(@Valid @RequestBody CreateConventionRequest req,
                                          @AuthenticationPrincipal AuthPrincipal principal) {
        Convention c = new Convention();
        c.setSlug(req.slug().trim().toLowerCase());
        c.setName(safety.sanitizePlainText(req.name()));
        c.setCity(safety.sanitizePlainText(req.city()));
        c.setVenueName(safety.sanitizePlainText(req.venueName()));
        c.setStartDate(req.startDate());
        c.setEndDate(req.endDate());
        c.setSummary(safety.sanitizePlainText(req.summary()));
        c.setDetailMarkdown(safety.sanitizeMarkdownText(req.detailMarkdown()));
        c.setCoverMediaId(req.coverMediaId());
        c.setOfficialInfoUrl(req.officialInfoUrl() == null ? "" : req.officialInfoUrl());
        c.setStatus("PUBLISHED");
        c.setCreatedBy(principal.userId());
        c.setCreatedAt(OffsetDateTime.now());
        c.setUpdatedAt(OffsetDateTime.now());
        conventionMapper.insert(c);
        return ApiResponse.ok(c);
    }

    public record CreateConventionRequest(
            @NotBlank String slug,
            @NotBlank String name,
            @NotBlank String city,
            String venueName,
            @NotNull LocalDate startDate,
            @NotNull LocalDate endDate,
            String summary,
            String detailMarkdown,
            Long coverMediaId,
            String officialInfoUrl
    ) {}
}
