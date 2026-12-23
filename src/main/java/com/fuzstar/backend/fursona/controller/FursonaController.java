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
import com.fuzstar.backend.fursona.model.FursonaImage;
import com.fuzstar.backend.fursona.model.FursonaRelation;
import com.fuzstar.backend.fursona.model.FursonaRevision;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.fursona.service.FursonaService;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Fursonas & Fursuits")
public class FursonaController {

    private final FursonaMapper fursonaMapper;
    private final FursuitMapper fursuitMapper;
    private final FursonaService fursonaService;
    private final AbacPolicyEngine abac;
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();
    private final SensitiveWordSafetyAdapter safety;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;

    public FursonaController(FursonaMapper fursonaMapper,
                             FursuitMapper fursuitMapper,
                             FursonaService fursonaService,
                             AbacPolicyEngine abac,
                             SensitiveWordSafetyAdapter safety) {
        this.fursonaMapper = fursonaMapper;
        this.fursuitMapper = fursuitMapper;
        this.fursonaService = fursonaService;
        this.abac = abac;
        this.safety = safety;
    }

    @PostMapping("/api/v1/fursonas")
    @RequireFeature(configKey = "feature.fursona.enabled", penaltyFeature = "CREATE_FURSONA", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a fursona character dossier")
    public ApiResponse<Fursona> createFursona(@Valid @RequestBody CreateFursonaRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        String visibility = req.visibility() == null ? "PUBLIC" : req.visibility();
        String watermarkPolicy = req.watermarkPolicy() == null ? "DEFAULT_ON" : req.watermarkPolicy();
        if (!List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid fursona visibility");
        }
        if (!List.of("FORCE_ON", "DEFAULT_ON", "OFF").contains(watermarkPolicy)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid watermark policy");
        }
        List<String> tags = req.tags() == null ? List.of() : req.tags().stream()
                .filter(t -> t != null && !t.isBlank()).map(String::trim).distinct().limit(20).toList();
        if (tags.stream().anyMatch(t -> t.length() > 32)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Tag too long");
        }
        String palette = req.colorPaletteJson() == null || req.colorPaletteJson().isBlank() ? "[]" : req.colorPaletteJson().trim();
        try {
            JsonNode paletteNode = JSON_MAPPER.readTree(palette);
            if (!paletteNode.isArray()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "colorPaletteJson must be a JSON array");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "colorPaletteJson must be valid JSON");
        }
        if (req.designerCreditJson() != null && !req.designerCreditJson().isBlank()) {
            try {
                JsonNode dcNode = JSON_MAPPER.readTree(req.designerCreditJson().trim());
                if (!dcNode.isObject() && !dcNode.isArray()) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "designerCreditJson must be valid JSON object or array");
                }
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "designerCreditJson must be valid JSON");
            }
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
        if (!List.of("HEAD_ONLY", "PARTIAL", "FULLSUIT", "KIGURUMI").contains(suitType)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid suit type");
        }
        String visibility = req.visibility() == null ? "PUBLIC" : req.visibility();
        if (!List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid fursuit visibility");
        }
        Fursuit s = new Fursuit();
        s.setOwnerUserId(principal.userId());
        s.setFursonaId(req.fursonaId());
        s.setName(safety.sanitizePlainText(req.name()));
        s.setSuitType(suitType);
        s.setMakerCredit(validateJsonObjectOrArray(req.makerCreditJson(), "makerCreditJson"));
        s.setDebutDate(req.debutDate());
        s.setCareNotes(safety.sanitizeMarkdownText(req.careNotes()));
        s.setVisibility(visibility);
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

    @PutMapping("/api/v1/fursonas/{id}")
    @RequireFeature(configKey = "feature.fursona.enabled", penaltyFeature = "CREATE_FURSONA", blockWhenMuted = true)
    @Operation(summary = "Update a fursona and automatically save previous version snapshot")
    public ApiResponse<Fursona> updateFursona(@PathVariable Long id,
                                              @RequestBody UpdateFursonaRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.updateWithRevision(
                id, principal.userId(), req.name(), req.species(), req.subSpecies(),
                req.genderLabel(), req.tagline(), req.loreMarkdown(), req.colorPaletteJson(),
                req.tags(), req.visibility(), req.watermarkPolicy(), req.designerCreditJson(), req.changeSummary()));
    }

    @DeleteMapping("/api/v1/fursonas/{id}")
    public ApiResponse<Void> deleteFursona(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        fursonaService.softDelete(id, principal.userId());
        return ApiResponse.ok();
    }

    @GetMapping("/api/v1/fursonas/{id}/revisions")
    @Operation(summary = "List fursona revision history snapshots")
    public ApiResponse<List<FursonaRevision>> listRevisions(@PathVariable Long id,
                                                            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.listRevisions(id,
                principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PostMapping("/api/v1/fursonas/{id}/images")
    @RequireFeature(configKey = "feature.fursona.enabled", penaltyFeature = "UPLOAD_MEDIA", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<FursonaImage> addImage(@PathVariable Long id,
                                              @Valid @RequestBody AddFursonaImageRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        if (mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(principal.userId(), req.mediaId());
        }
        return ApiResponse.ok(fursonaService.addImage(id, principal.userId(), req.mediaId(), req.imageRole(), req.caption(), req.sortOrder()));
    }

    @DeleteMapping("/api/v1/fursonas/{id}/images/{imageId}")
    public ApiResponse<Void> removeImage(@PathVariable Long id,
                                         @PathVariable Long imageId,
                                         @AuthenticationPrincipal AuthPrincipal principal) {
        fursonaService.removeImage(id, imageId, principal.userId());
        return ApiResponse.ok();
    }

    @PostMapping("/api/v1/fursonas/{id}/relations")
    @RequireFeature(configKey = "feature.fursona.enabled", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<FursonaRelation> createRelation(@PathVariable Long id,
                                                       @Valid @RequestBody CreateRelationRequest req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.createRelation(id, req.targetFursonaId(),
                principal.userId(), req.relationType(), req.description()));
    }

    @PostMapping("/api/v1/fursonas/relations/{relationId}/review")
    public ApiResponse<FursonaRelation> reviewRelation(@PathVariable Long relationId,
                                                       @Valid @RequestBody ReviewRelationRequest req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.reviewRelation(relationId, principal.userId(), req.approve()));
    }

    @GetMapping("/api/v1/fursonas/{id}/gallery")
    @Operation(summary = "Aggregated fursona gallery (reference sheets + approved claimed artworks + relations)")
    public ApiResponse<Map<String, Object>> gallery(@PathVariable Long id,
                                                    @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursonaService.getGallery(id,
                principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PutMapping("/api/v1/fursuits/{id}")
    @RequireFeature(configKey = "feature.fursuit.enabled", penaltyFeature = "CREATE_FURSUIT", blockWhenMuted = true)
    public ApiResponse<Fursuit> updateFursuit(@PathVariable Long id,
                                              @RequestBody CreateFursuitRequest req,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        Fursuit s = fursuitMapper.selectById(id);
        if (s == null || s.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        if (!s.getOwnerUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this fursuit");
        }
        if (req.fursonaId() != null) {
            Fursona linked = fursonaMapper.selectById(req.fursonaId());
            if (linked == null || linked.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Linked fursona not found");
            }
            if (!principal.userId().equals(linked.getOwnerUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Cannot link another user's fursona");
            }
        }
        if (req.suitType() != null && !List.of("HEAD_ONLY", "PARTIAL", "FULLSUIT", "KIGURUMI").contains(req.suitType())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid suit type");
        }
        if (req.visibility() != null && !List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(req.visibility())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid fursuit visibility");
        }
        if (req.name() != null && !req.name().isBlank()) s.setName(safety.sanitizePlainText(req.name()));
        if (req.fursonaId() != null) s.setFursonaId(req.fursonaId());
        if (req.suitType() != null) s.setSuitType(req.suitType());
        if (req.makerCreditJson() != null) {
            s.setMakerCredit(validateJsonObjectOrArray(req.makerCreditJson(), "makerCreditJson"));
        }
        if (req.debutDate() != null) s.setDebutDate(req.debutDate());
        if (req.careNotes() != null) s.setCareNotes(safety.sanitizeMarkdownText(req.careNotes()));
        if (req.visibility() != null) s.setVisibility(req.visibility());
        s.setUpdatedAt(OffsetDateTime.now());
        fursuitMapper.updateById(s);
        return ApiResponse.ok(s);
    }

    @DeleteMapping("/api/v1/fursuits/{id}")
    public ApiResponse<Void> deleteFursuit(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        Fursuit s = fursuitMapper.selectById(id);
        if (s == null || s.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        if (!s.getOwnerUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this fursuit");
        }
        s.setDeletedAt(OffsetDateTime.now());
        s.setUpdatedAt(OffsetDateTime.now());
        fursuitMapper.updateById(s);
        return ApiResponse.ok();
    }

    private String validateJsonObjectOrArray(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            JsonNode node = JSON_MAPPER.readTree(raw.trim());
            if (!node.isObject() && !node.isArray()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " must be a JSON object or array");
            }
            return raw.trim();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " must be valid JSON");
        }
    }

    public record UpdateFursonaRequest(
            String name, String species, String subSpecies, String genderLabel,
            String tagline, String loreMarkdown, String colorPaletteJson,
            List<String> tags, String visibility, String watermarkPolicy,
            String designerCreditJson, String changeSummary
    ) {}

    public record AddFursonaImageRequest(@NotNull Long mediaId, @Size(max = 32) String imageRole,
                                         @Size(max = 300) String caption, Integer sortOrder) {}
    public record CreateRelationRequest(@NotNull Long targetFursonaId, @NotBlank @Size(max = 32) String relationType,
                                        @Size(max = 500) String description) {}
    public record ReviewRelationRequest(@NotNull Boolean approve) {}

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
