package com.fuzstar.backend.fursona.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.audit.service.AuditService;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.PublicContentCache;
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
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Fursonas & Fursuits")
public class FursonaController {

    private final FursonaMapper fursonaMapper;
    private final FursuitMapper fursuitMapper;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;
    private final PublicContentCache publicCache;
    private final ObjectMapper objectMapper;
    private final AuditService auditService;

    private static final List<String> VISIBILITIES = List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE");
    private static final List<String> WATERMARK_POLICIES = List.of("FORCE_ON", "DEFAULT_ON", "OFF");
    private static final List<String> SUIT_TYPES = List.of("HEAD_ONLY", "PARTIAL", "FULLSUIT", "KIGURUMI");

    public FursonaController(FursonaMapper fursonaMapper,
                             FursuitMapper fursuitMapper,
                             AbacPolicyEngine abac,
                             SensitiveWordSafetyAdapter safety,
                             PublicContentCache publicCache,
                             ObjectMapper objectMapper,
                             AuditService auditService) {
        this.fursonaMapper = fursonaMapper;
        this.fursuitMapper = fursuitMapper;
        this.abac = abac;
        this.safety = safety;
        this.publicCache = publicCache;
        this.objectMapper = objectMapper;
        this.auditService = auditService;
    }

    @PostMapping("/api/v1/fursonas")
    @RequireFeature(configKey = "feature.fursona.enabled", penaltyFeature = "CREATE_FURSONA", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a fursona character dossier")
    public ApiResponse<Fursona> createFursona(@Valid @RequestBody CreateFursonaRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        String visibility = req.visibility() == null ? "PUBLIC" : req.visibility();
        String watermarkPolicy = req.watermarkPolicy() == null ? "DEFAULT_ON" : req.watermarkPolicy();
        if (!VISIBILITIES.contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid fursona visibility");
        }
        if (!WATERMARK_POLICIES.contains(watermarkPolicy)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid watermark policy");
        }
        List<String> tags = req.tags() == null ? List.of() : req.tags().stream()
                .filter(t -> t != null && !t.isBlank()).map(String::trim).distinct().limit(20).toList();
        if (tags.stream().anyMatch(t -> t.length() > 32)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Tag too long");
        }
        String palette = req.colorPaletteJson() == null || req.colorPaletteJson().isBlank() ? "[]" : req.colorPaletteJson();
        validateJsonArray(palette, "colorPaletteJson");
        if (req.designerCreditJson() != null && !req.designerCreditJson().isBlank()) {
            validateJsonObjectOrArray(req.designerCreditJson(), "designerCreditJson");
        }
        Fursona f = new Fursona();
        f.setOwnerUserId(principal.userId());
        f.setName(safety.sanitizePlainText(req.name()));
        f.setSpecies(safety.sanitizePlainText(req.species()));
        f.setSubSpecies(safety.sanitizePlainText(req.subSpecies()));
        f.setGenderLabel(safety.sanitizePlainText(req.genderLabel()));
        f.setTagline(safety.sanitizePlainText(req.tagline()));
        f.setLoreMarkdown(safety.sanitizeMarkdownText(req.loreMarkdown()));
        f.setColorPalette(palette);
        f.setTags(tags);
        f.setVisibility(visibility);
        f.setWatermarkPolicy(watermarkPolicy);
        f.setDesignerCredit(req.designerCreditJson());
        f.setCurrentVersion(1);
        f.setCreatedAt(OffsetDateTime.now());
        f.setUpdatedAt(OffsetDateTime.now());
        fursonaMapper.insert(f);
        publicCache.evictByPrefix("fursonas:list:");
        publicCache.evict("fursona:pub:" + f.getId());
        auditService.record(principal.userId(), "FURSONA_CREATED", "FURSONA", String.valueOf(f.getId()),
                Map.of("visibility", visibility));
        return ApiResponse.ok(f);
    }

    @GetMapping("/api/v1/fursonas/{id}")
    @Operation(summary = "Get a fursona dossier by ID")
    public ApiResponse<Fursona> getFursona(@PathVariable Long id,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        boolean anonymous = principal == null;
        Fursona f = anonymous
                ? publicCache.get("fursona:pub:" + id, () -> {
                    Fursona hit = fursonaMapper.selectById(id);
                    if (hit == null || hit.getDeletedAt() != null || !"PUBLIC".equals(hit.getVisibility())) return null;
                    return hit;
                })
                : fursonaMapper.selectById(id);
        if (f == null || f.getDeletedAt() != null || (anonymous && !"PUBLIC".equals(f.getVisibility()))) {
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
        String key = "fursonas:list:" + (species == null ? "" : species.trim()) + ":" + (ownerUserId == null ? "" : ownerUserId);
        return ApiResponse.ok(publicCache.get(key, () -> fursonaMapper.selectList(new LambdaQueryWrapper<Fursona>()
                .eq(Fursona::getVisibility, "PUBLIC")
                .isNull(Fursona::getDeletedAt)
                .eq(ownerUserId != null, Fursona::getOwnerUserId, ownerUserId)
                .eq(species != null && !species.isBlank(), Fursona::getSpecies, species)
                .orderByDesc(Fursona::getCreatedAt)
                .last("LIMIT 50"))));
    }

    @PostMapping("/api/v1/fursuits")
    @RequireFeature(configKey = "feature.fursuit.enabled", penaltyFeature = "CREATE_FURSUIT", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a fursuit archive entry linked to a fursona")
    public ApiResponse<Fursuit> createFursuit(@Valid @RequestBody CreateFursuitRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        if (req.fursonaId() != null) {
            Fursona linked = fursonaMapper.selectById(req.fursonaId());
            if (linked == null || linked.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Linked fursona not found");
            }
            if (!principal.userId().equals(linked.getOwnerUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Cannot link another user's fursona");
            }
        }
        String suitType = req.suitType() == null ? "PARTIAL" : req.suitType();
        if (!SUIT_TYPES.contains(suitType)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid suit type");
        }
        String visibility = req.visibility() == null ? "PUBLIC" : req.visibility();
        if (!VISIBILITIES.contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid fursuit visibility");
        }
        if (req.makerCreditJson() != null && !req.makerCreditJson().isBlank()) {
            validateJsonObjectOrArray(req.makerCreditJson(), "makerCreditJson");
        }
        Fursuit s = new Fursuit();
        s.setOwnerUserId(principal.userId());
        s.setFursonaId(req.fursonaId());
        s.setName(safety.sanitizePlainText(req.name()));
        s.setSuitType(suitType);
        s.setMakerCredit(req.makerCreditJson());
        s.setDebutDate(req.debutDate());
        s.setCareNotes(safety.sanitizeMarkdownText(req.careNotes()));
        s.setVisibility(visibility);
        s.setCreatedAt(OffsetDateTime.now());
        s.setUpdatedAt(OffsetDateTime.now());
        fursuitMapper.insert(s);
        publicCache.evict("fursuit:pub:" + s.getId());
        auditService.record(principal.userId(), "FURSUIT_CREATED", "FURSUIT", String.valueOf(s.getId()),
                Map.of("visibility", visibility));
        return ApiResponse.ok(s);
    }

    @GetMapping("/api/v1/fursuits/{id}")
    public ApiResponse<Fursuit> getFursuit(@PathVariable Long id,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        boolean anonymous = principal == null;
        Fursuit s = anonymous
                ? publicCache.get("fursuit:pub:" + id, () -> {
                    Fursuit hit = fursuitMapper.selectById(id);
                    if (hit == null || hit.getDeletedAt() != null || !"PUBLIC".equals(hit.getVisibility())) return null;
                    return hit;
                })
                : fursuitMapper.selectById(id);
        if (s == null || s.getDeletedAt() != null || (anonymous && !"PUBLIC".equals(s.getVisibility()))) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanView(viewerId, role, s.getOwnerUserId(), s.getVisibility(), "APPROVED");
        return ApiResponse.ok(s);
    }


    private void validateJsonArray(String json, String field) {
        try {
            if (json == null || !objectMapper.readTree(json).isArray()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " must be a JSON array");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " must be valid JSON array");
        }
    }

    private void validateJsonObjectOrArray(String json, String field) {
        try {
            var node = objectMapper.readTree(json);
            if (node == null || !(node.isObject() || node.isArray())) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " must be JSON object or array");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " must be valid JSON");
        }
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
