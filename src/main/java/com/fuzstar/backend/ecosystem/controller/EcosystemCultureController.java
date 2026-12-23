package com.fuzstar.backend.ecosystem.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.ecosystem.model.*;
import com.fuzstar.backend.ecosystem.service.ColorPaletteAndCareService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
    @Operation(summary = "Save a fursona color palette card")
    public ApiResponse<FursonaColorPalette> savePalette(@AuthenticationPrincipal AuthPrincipal principal,
                                                        @PathVariable Long fursonaId,
                                                        @Valid @RequestBody PaletteRequest req) {
        return ApiResponse.ok(service.savePalette(fursonaId, req.name(), req.hexColors(), req.sourceMediaId(), principal.userId()));
    }

    @GetMapping("/fursonas/{fursonaId}/palettes")
    public ApiResponse<List<FursonaColorPalette>> listPalettes(@PathVariable Long fursonaId) {
        return ApiResponse.ok(service.listPalettes(fursonaId));
    }

    @PostMapping("/fursuits/{fursuitId}/care-logs")
    public ApiResponse<FursuitCareLog> addCareLog(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long fursuitId,
                                                  @Valid @RequestBody CareLogRequest req) {
        return ApiResponse.ok(service.addCareLog(
                fursuitId, req.careType(), req.notes(), req.storageSpec(), req.performedAt(), req.nextDueAt(), principal.userId()));
    }

    @GetMapping("/fursuits/{fursuitId}/care-logs")
    public ApiResponse<List<FursuitCareLog>> listCareLogs(@PathVariable Long fursuitId) {
        return ApiResponse.ok(service.listCareLogs(fursuitId));
    }

    @GetMapping("/fursuits/{fursuitId}/care-reminders")
    public ApiResponse<List<FursuitCareLog>> listReminders(@PathVariable Long fursuitId,
                                                           @RequestParam(defaultValue = "30") int withinDays) {
        return ApiResponse.ok(service.listDueReminders(fursuitId, OffsetDateTime.now().plusDays(Math.max(1, withinDays))));
    }

    @PostMapping("/checklists")
    public ApiResponse<ConventionChecklist> createChecklist(@AuthenticationPrincipal AuthPrincipal principal,
                                                            @Valid @RequestBody ChecklistRequest req) {
        return ApiResponse.ok(service.createChecklist(
                req.conventionId(), principal.userId(), req.title(), Boolean.TRUE.equals(req.isTemplate())));
    }

    @PostMapping("/checklists/{checklistId}/items")
    public ApiResponse<ConventionChecklistItem> addItem(@PathVariable Long checklistId,
                                                        @Valid @RequestBody ChecklistItemRequest req) {
        return ApiResponse.ok(service.addChecklistItem(checklistId, req.label(), req.category(), req.sortOrder()));
    }

    @PatchMapping("/checklists/items/{itemId}")
    public ApiResponse<ConventionChecklistItem> toggleItem(@PathVariable Long itemId, @RequestParam boolean checked) {
        return ApiResponse.ok(service.toggleChecklistItem(itemId, checked));
    }

    @GetMapping("/checklists/{checklistId}")
    public ApiResponse<Map<String, Object>> getChecklist(@PathVariable Long checklistId) {
        return ApiResponse.ok(service.getChecklistProgress(checklistId));
    }

    public record PaletteRequest(@NotBlank String name, @NotNull List<String> hexColors, Long sourceMediaId) {}
    public record CareLogRequest(@NotBlank String careType, String notes, String storageSpec,
                                 OffsetDateTime performedAt, OffsetDateTime nextDueAt) {}
    public record ChecklistRequest(Long conventionId, @NotBlank String title, Boolean isTemplate) {}
    public record ChecklistItemRequest(@NotBlank String label, String category, int sortOrder) {}
}
