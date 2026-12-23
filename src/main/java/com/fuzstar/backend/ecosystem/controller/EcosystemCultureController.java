package com.fuzstar.backend.ecosystem.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.ecosystem.model.*;
import com.fuzstar.backend.ecosystem.service.ColorPaletteAndCareService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/ecosystem/culture")
@Tag(name = "Ecosystem - Palettes, Fursuit Care & Convention Checklists")
public class EcosystemCultureController {

    private final ColorPaletteAndCareService service;

    public EcosystemCultureController(ColorPaletteAndCareService service) {
        this.service = service;
    }

    @PostMapping("/fursonas/{fursonaId}/palettes")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Save a fursona color palette card")
    public ApiResponse<FursonaColorPalette> savePalette(@AuthenticationPrincipal AuthPrincipal principal,
                                                        @PathVariable Long fursonaId,
                                                        @Valid @RequestBody PaletteRequest req) {
        return ApiResponse.ok(service.savePalette(fursonaId, req.name(), req.hexColors(), req.sourceMediaId(), principal.userId()));
    }

    @GetMapping("/fursonas/{fursonaId}/palettes")
    public ApiResponse<List<FursonaColorPalette>> listPalettes(@AuthenticationPrincipal AuthPrincipal principal,
                                                              @PathVariable Long fursonaId) {
        return ApiResponse.ok(service.listPalettes(
                fursonaId, principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PostMapping("/fursuits/{fursuitId}/care-logs")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<FursuitCareLog> addCareLog(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long fursuitId,
                                                  @Valid @RequestBody CareLogRequest req) {
        return ApiResponse.ok(service.addCareLog(
                fursuitId, req.careType(), req.notes(), req.storageSpec(), req.performedAt(), req.nextDueAt(), principal.userId()));
    }

    @GetMapping("/fursuits/{fursuitId}/care-logs")
    public ApiResponse<List<FursuitCareLog>> listCareLogs(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @PathVariable Long fursuitId) {
        return ApiResponse.ok(service.listCareLogs(
                fursuitId, principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @GetMapping("/fursuits/{fursuitId}/care-reminders")
    public ApiResponse<List<FursuitCareLog>> listReminders(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @PathVariable Long fursuitId,
                                                           @RequestParam(defaultValue = "30") int withinDays) {
        int clamped = Math.min(365, Math.max(1, withinDays));
        return ApiResponse.ok(service.listDueReminders(
                fursuitId, OffsetDateTime.now().plusDays(clamped),
                principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PostMapping("/checklists")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<ConventionChecklist> createChecklist(@AuthenticationPrincipal AuthPrincipal principal,
                                                            @Valid @RequestBody ChecklistRequest req) {
        return ApiResponse.ok(service.createChecklist(
                req.conventionId(), principal.userId(), req.title(), Boolean.TRUE.equals(req.isTemplate())));
    }

    @PostMapping("/checklists/{checklistId}/items")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<ConventionChecklistItem> addItem(@AuthenticationPrincipal AuthPrincipal principal,
                                                        @PathVariable Long checklistId,
                                                        @Valid @RequestBody ChecklistItemRequest req) {
        return ApiResponse.ok(service.addChecklistItem(
                checklistId, principal.userId(), principal.role(), req.label(), req.category(), req.sortOrder()));
    }

    @PatchMapping("/checklists/items/{itemId}")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<ConventionChecklistItem> toggleItem(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @PathVariable Long itemId,
                                                           @RequestParam boolean checked) {
        return ApiResponse.ok(service.toggleChecklistItem(itemId, principal.userId(), principal.role(), checked));
    }

    @GetMapping("/checklists/{checklistId}")
    public ApiResponse<Map<String, Object>> getChecklist(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @PathVariable Long checklistId) {
        return ApiResponse.ok(service.getChecklistProgress(
                checklistId, principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    public record PaletteRequest(@NotBlank @Size(max = 100) String name,
                                 @NotNull @Size(min = 1, max = 20) List<@Pattern(regexp = "^#[0-9a-fA-F]{6}$") String> hexColors,
                                 Long sourceMediaId) {}
    public record CareLogRequest(@NotBlank @Pattern(regexp = "^(?i)(WASH|BRUSH|FAN_CHECK|REPAIR|STORAGE)$") String careType,
                                 @Size(max = 2000) String notes,
                                 @Size(max = 200) String storageSpec,
                                 OffsetDateTime performedAt, OffsetDateTime nextDueAt) {}
    public record ChecklistRequest(Long conventionId,
                                   @NotBlank @Size(max = 140) String title,
                                   Boolean isTemplate) {}
    public record ChecklistItemRequest(@NotBlank @Size(max = 160) String label,
                                       @Pattern(regexp = "^(?i)(GENERAL|FURSUIT|PHOTO|DOCS)$") String category,
                                       int sortOrder) {}
}
