package com.fuzstar.backend.convention.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.convention.model.ConventionSchedule;
import com.fuzstar.backend.convention.service.ConventionScheduleService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Convention Schedules (Pure Wiki) & Yearly Recap")
public class ConventionScheduleController {

    private final ConventionScheduleService service;

    public ConventionScheduleController(ConventionScheduleService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/conventions/{conventionId}/schedules")
    public ApiResponse<List<ConventionSchedule>> listSchedules(@PathVariable Long conventionId) {
        return ApiResponse.ok(service.listSchedules(conventionId));
    }

    @PostMapping("/api/v1/admin/conventions/{conventionId}/schedules")
    @PreAuthorize("@rbac.hasPerm('convention:review')")
    public ApiResponse<ConventionSchedule> createSchedule(@PathVariable Long conventionId,
                                                          @Valid @RequestBody CreateScheduleRequest req,
                                                          @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.createSchedule(conventionId, req.title(), req.stageLocation(),
                req.description(), req.startAt(), req.endAt(), principal.userId()));
    }

    @PostMapping("/api/v1/conventions/schedules/{scheduleId}/bookmark")
    public ApiResponse<Void> bookmark(@PathVariable Long scheduleId, @AuthenticationPrincipal AuthPrincipal principal) {
        service.bookmark(scheduleId, principal.userId());
        return ApiResponse.ok();
    }

    @DeleteMapping("/api/v1/conventions/schedules/{scheduleId}/bookmark")
    public ApiResponse<Void> unbookmark(@PathVariable Long scheduleId, @AuthenticationPrincipal AuthPrincipal principal) {
        service.unbookmark(scheduleId, principal.userId());
        return ApiResponse.ok();
    }

    @GetMapping("/api/v1/conventions/schedules/my-bookmarks")
    public ApiResponse<List<ConventionSchedule>> myBookmarks(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.myBookmarks(principal.userId()));
    }

    @GetMapping("/api/v1/users/me/yearly-recap")
    @Operation(summary = "Aggregate current user's yearly convention check-ins, fursuit outings, and published artworks")
    public ApiResponse<Map<String, Object>> yearlyRecap(@RequestParam(required = false) Integer year,
                                                        @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.yearlyRecap(principal.userId(), year));
    }

    public record CreateScheduleRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 200) String stageLocation,
            @Size(max = 4000) String description,
            @NotNull OffsetDateTime startAt,
            OffsetDateTime endAt
    ) {}
}
