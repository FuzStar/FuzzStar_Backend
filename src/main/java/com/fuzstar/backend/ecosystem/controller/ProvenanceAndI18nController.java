package com.fuzstar.backend.ecosystem.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.ecosystem.model.ArtworkProvenanceRecord;
import com.fuzstar.backend.ecosystem.model.ContentTranslation;
import com.fuzstar.backend.ecosystem.service.ProvenanceAndI18nService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/ecosystem")
@Tag(name = "Ecosystem - Provenance & i18n Translations")
public class ProvenanceAndI18nController {

    private final ProvenanceAndI18nService service;

    public ProvenanceAndI18nController(ProvenanceAndI18nService service) {
        this.service = service;
    }

    @PostMapping("/provenance/{artworkId}")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<ArtworkProvenanceRecord> append(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long artworkId,
                                                       @Valid @RequestBody ProvenanceRequest req) {
        return ApiResponse.ok(service.appendProvenance(
                artworkId, req.fileSha256(), req.wipMediaIds(), req.note(), principal.userId()));
    }

    @GetMapping("/provenance/{artworkId}/bundle")
    public ApiResponse<Map<String, Object>> bundle(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long artworkId) {
        return ApiResponse.ok(service.verifyAndExportBundle(
                artworkId, principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PutMapping("/i18n/translations")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<ContentTranslation> upsertTranslation(@AuthenticationPrincipal AuthPrincipal principal,
                                                             @Valid @RequestBody TranslationRequest req) {
        return ApiResponse.ok(service.upsertTranslation(
                req.targetType(), req.targetId(), req.locale(), req.title(), req.description(),
                principal.userId(), principal.role()));
    }

    @GetMapping("/i18n/translations")
    public ApiResponse<List<ContentTranslation>> listTranslations(@AuthenticationPrincipal AuthPrincipal principal,
                                                                  @RequestParam String targetType,
                                                                  @RequestParam Long targetId) {
        return ApiResponse.ok(service.listTranslations(
                targetType, targetId,
                principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    public record ProvenanceRequest(@NotBlank @Pattern(regexp = "^[0-9a-fA-F]{64}$") String fileSha256,
                                    @Size(max = 20) List<@NotNull Long> wipMediaIds,
                                    @Size(max = 300) String note) {}
    public record TranslationRequest(@NotBlank @Pattern(regexp = "^(?i)(ARTWORK|FURSONA|CONVENTION|ANNOUNCEMENT)$") String targetType,
                                     @NotNull Long targetId,
                                     @NotBlank @Size(max = 16) String locale,
                                     @Size(max = 200) String title,
                                     @Size(max = 5000) String description) {}
}
