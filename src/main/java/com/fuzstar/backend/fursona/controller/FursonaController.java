package com.fuzstar.backend.fursona.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@RestController
@Tag(name = "Fursonas & Fursuits")
public class FursonaController {

    private final FursonaMapper fursonaMapper;
    private final FursuitMapper fursuitMapper;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;

    public FursonaController(FursonaMapper fursonaMapper,
                             FursuitMapper fursuitMapper,
                             AbacPolicyEngine abac,
                             SensitiveWordSafetyAdapter safety) {
        this.fursonaMapper = fursonaMapper;
        this.fursuitMapper = fursuitMapper;
        this.abac = abac;
        this.safety = safety;
    }

    @PostMapping("/api/v1/fursonas")
    @RequireFeature(configKey = "feature.fursona.enabled", penaltyFeature = "CREATE_FURSONA", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a fursona character dossier")
    public ApiResponse<Fursona> createFursona(@Valid @RequestBody CreateFursonaRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        Fursona f = new Fursona();
        f.setOwnerUserId(principal.userId());
        f.setName(safety.sanitizePlainText(req.name()));
        f.setSpecies(safety.sanitizePlainText(req.species()));
        f.setSubSpecies(safety.sanitizePlainText(req.subSpecies()));
        f.setGenderLabel(safety.sanitizePlainText(req.genderLabel()));
        f.setTagline(safety.sanitizePlainText(req.tagline()));
        f.setLoreMarkdown(safety.sanitizeMarkdownText(req.loreMarkdown()));
        f.setColorPalette(req.colorPaletteJson() == null ? "[]" : req.colorPaletteJson());
        f.setTags(req.tags() == null ? List.of() : req.tags());
        f.setVisibility(req.visibility() == null ? "PUBLIC" : req.visibility());
        f.setWatermarkPolicy(req.watermarkPolicy() == null ? "DEFAULT_ON" : req.watermarkPolicy());
        f.setDesignerCredit(req.designerCreditJson());
        f.setCurrentVersion(1);
        f.setCreatedAt(OffsetDateTime.now());
        f.setUpdatedAt(OffsetDateTime.now());
        fursonaMapper.insert(f);
        return ApiResponse.ok(f);
    }

    @GetMapping("/api/v1/fursonas/{id}")
    @Operation(summary = "Get a fursona dossier by ID")
    public ApiResponse<Fursona> getFursona(@PathVariable Long id,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        Fursona f = fursonaMapper.selectById(id);
        if (f == null || f.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanView(viewerId, role, f.getOwnerUserId(), f.getVisibility(), "APPROVED");
        return ApiResponse.ok(f);
    }

    @GetMapping("/api/v1/fursonas")
    @Operation(summary = "List public fursonas (chronological / species filter, no recommendation algorithm)")
    public ApiResponse<List<Fursona>> listFursonas(@RequestParam(required = false) String species,
                                                   @RequestParam(required = false) Long ownerUserId) {
        return ApiResponse.ok(fursonaMapper.selectList(new LambdaQueryWrapper<Fursona>()
                .eq(Fursona::getVisibility, "PUBLIC")
                .isNull(Fursona::getDeletedAt)
                .eq(ownerUserId != null, Fursona::getOwnerUserId, ownerUserId)
                .eq(species != null && !species.isBlank(), Fursona::getSpecies, species)
                .orderByDesc(Fursona::getCreatedAt)
                .last("LIMIT 50")));
    }

    @PostMapping("/api/v1/fursuits")
    @RequireFeature(configKey = "feature.fursuit.enabled", penaltyFeature = "CREATE_FURSUIT", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a fursuit archive entry linked to a fursona")
    public ApiResponse<Fursuit> createFursuit(@Valid @RequestBody CreateFursuitRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        Fursuit s = new Fursuit();
        s.setOwnerUserId(principal.userId());
        s.setFursonaId(req.fursonaId());
        s.setName(safety.sanitizePlainText(req.name()));
        s.setSuitType(req.suitType() == null ? "PARTIAL" : req.suitType());
        s.setMakerCredit(req.makerCreditJson());
        s.setDebutDate(req.debutDate());
        s.setCareNotes(safety.sanitizeMarkdownText(req.careNotes()));
        s.setVisibility(req.visibility() == null ? "PUBLIC" : req.visibility());
        s.setCreatedAt(OffsetDateTime.now());
        s.setUpdatedAt(OffsetDateTime.now());
        fursuitMapper.insert(s);
        return ApiResponse.ok(s);
    }

    @GetMapping("/api/v1/fursuits/{id}")
    public ApiResponse<Fursuit> getFursuit(@PathVariable Long id,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        Fursuit s = fursuitMapper.selectById(id);
        if (s == null || s.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanView(viewerId, role, s.getOwnerUserId(), s.getVisibility(), "APPROVED");
        return ApiResponse.ok(s);
    }

    public record CreateFursonaRequest(
            @NotBlank String name,
            @NotBlank String species,
            String subSpecies,
            String genderLabel,
            String tagline,
            String loreMarkdown,
            String colorPaletteJson,
            List<String> tags,
            String visibility,
            String watermarkPolicy,
            String designerCreditJson
    ) {}

    public record CreateFursuitRequest(
            Long fursonaId,
            @NotBlank String name,
            String suitType,
            String makerCreditJson,
            LocalDate debutDate,
            String careNotes,
            String visibility
    ) {}
}
