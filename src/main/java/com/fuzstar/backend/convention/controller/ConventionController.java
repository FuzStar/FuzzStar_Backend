package com.fuzstar.backend.convention.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.convention.mapper.ConventionCheckinMapper;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.convention.model.ConventionCheckin;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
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
import java.util.Map;

@RestController
@RequestMapping("/api/v1/conventions")
@Tag(name = "Conventions (Pure-Info Wiki - No Ticketing)")
public class ConventionController {

    private final ConventionMapper conventionMapper;
    private final ConventionCheckinMapper checkinMapper;
    private final ArtworkMapper artworkMapper;
    private final SensitiveWordSafetyAdapter safety;

    public ConventionController(ConventionMapper conventionMapper,
                                ConventionCheckinMapper checkinMapper,
                                ArtworkMapper artworkMapper,
                                SensitiveWordSafetyAdapter safety) {
        this.conventionMapper = conventionMapper;
        this.checkinMapper = checkinMapper;
        this.artworkMapper = artworkMapper;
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
        return ApiResponse.ok(requireBySlug(slug));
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

    @PostMapping("/{slug}/checkin")
    @RequireFeature(configKey = "feature.convention.enabled", penaltyFeature = "CONVENTION_CHECKIN", blockWhenMuted = true)
    @Operation(summary = "Check in to a convention (INTERESTED / ATTENDED / FURSUITING)")
    public ApiResponse<ConventionCheckin> checkin(@PathVariable String slug,
                                                  @RequestBody CheckinRequest req,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        Convention c = requireBySlug(slug);
        ConventionCheckin existing = checkinMapper.selectOne(new LambdaQueryWrapper<ConventionCheckin>()
                .eq(ConventionCheckin::getConventionId, c.getId())
                .eq(ConventionCheckin::getUserId, principal.userId()));
        if (existing == null) {
            existing = new ConventionCheckin();
            existing.setConventionId(c.getId());
            existing.setUserId(principal.userId());
            existing.setFursonaId(req.fursonaId());
            existing.setCheckinType(req.checkinType() == null ? "ATTENDED" : req.checkinType());
            existing.setNote(safety.sanitizePlainText(req.note()));
            existing.setCreatedAt(OffsetDateTime.now());
            checkinMapper.insert(existing);
        } else {
            existing.setFursonaId(req.fursonaId());
            if (req.checkinType() != null) existing.setCheckinType(req.checkinType());
            existing.setNote(safety.sanitizePlainText(req.note()));
            checkinMapper.updateById(existing);
        }
        return ApiResponse.ok(existing);
    }

    @DeleteMapping("/{slug}/checkin")
    public ApiResponse<Void> removeCheckin(@PathVariable String slug, @AuthenticationPrincipal AuthPrincipal principal) {
        Convention c = requireBySlug(slug);
        checkinMapper.delete(new LambdaQueryWrapper<ConventionCheckin>()
                .eq(ConventionCheckin::getConventionId, c.getId())
                .eq(ConventionCheckin::getUserId, principal.userId()));
        return ApiResponse.ok();
    }

    @GetMapping("/{slug}/checkins")
    public ApiResponse<Map<String, Object>> listCheckins(@PathVariable String slug) {
        Convention c = requireBySlug(slug);
        List<ConventionCheckin> list = checkinMapper.selectList(new LambdaQueryWrapper<ConventionCheckin>()
                .eq(ConventionCheckin::getConventionId, c.getId())
                .orderByDesc(ConventionCheckin::getCreatedAt)
                .last("LIMIT 100"));
        long count = checkinMapper.selectCount(new LambdaQueryWrapper<ConventionCheckin>()
                .eq(ConventionCheckin::getConventionId, c.getId()));
        return ApiResponse.ok(Map.of("total", count, "items", list));
    }

    @GetMapping("/{slug}/artworks")
    @Operation(summary = "List approved public photos/artworks linked to this convention")
    public ApiResponse<List<Artwork>> listArtworks(@PathVariable String slug) {
        Convention c = requireBySlug(slug);
        return ApiResponse.ok(artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getConventionId, c.getId())
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getPublishedAt)
                .last("LIMIT 50")));
    }

    private Convention requireBySlug(String slug) {
        Convention c = conventionMapper.selectOne(new LambdaQueryWrapper<Convention>()
                .eq(Convention::getSlug, slug));
        if (c == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Convention not found");
        }
        return c;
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

    public record CheckinRequest(Long fursonaId, String checkinType, String note) {}
}
