package com.fuzstar.backend.ecosystem.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.ecosystem.model.*;
import com.fuzstar.backend.ecosystem.service.ClubsAndExchangeService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/ecosystem/clubs")
@Tag(name = "Ecosystem - Clubs & Free Art Exchange")
public class ClubsAndExchangeController {

    private final ClubsAndExchangeService service;

    public ClubsAndExchangeController(ClubsAndExchangeService service) {
        this.service = service;
    }

    @PostMapping
    public ApiResponse<CommunityClub> createClub(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @Valid @RequestBody ClubRequest req) {
        return ApiResponse.ok(service.createClub(req.slug(), req.name(), req.description(), req.category(), principal.userId()));
    }

    @GetMapping
    public ApiResponse<List<CommunityClub>> listClubs(@RequestParam(required = false) String category) {
        return ApiResponse.ok(service.listClubs(category));
    }

    @PostMapping("/{clubId}/join")
    public ApiResponse<Void> join(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long clubId) {
        service.joinClub(clubId, principal.userId());
        return ApiResponse.ok();
    }

    @PostMapping("/{clubId}/leave")
    public ApiResponse<Void> leave(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long clubId) {
        service.leaveClub(clubId, principal.userId());
        return ApiResponse.ok();
    }

    @PostMapping("/art-exchange/events")
    public ApiResponse<ArtExchangeEvent> createEvent(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @Valid @RequestBody EventRequest req) {
        return ApiResponse.ok(service.createExchangeEvent(
                req.title(), req.theme(), req.startsAt(), req.endsAt(), principal.userId()));
    }

    @GetMapping("/art-exchange/events")
    public ApiResponse<List<ArtExchangeEvent>> listEvents() {
        return ApiResponse.ok(service.listExchangeEvents());
    }

    @PostMapping("/art-exchange/events/{eventId}/entries")
    public ApiResponse<ArtExchangeEntry> createEntry(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @PathVariable Long eventId,
                                                     @Valid @RequestBody EntryRequest req) {
        return ApiResponse.ok(service.createExchangeEntry(eventId, principal.userId(), req.targetUserId(), req.targetFursonaId()));
    }

    @PostMapping("/art-exchange/entries/{entryId}/complete")
    public ApiResponse<ArtExchangeEntry> completeEntry(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long entryId,
                                                       @RequestParam Long artworkId) {
        return ApiResponse.ok(service.completeExchangeEntry(entryId, principal.userId(), artworkId));
    }

    public record ClubRequest(@NotBlank String slug, @NotBlank String name, String description, String category) {}
    public record EventRequest(@NotBlank String title, String theme, @NotNull OffsetDateTime startsAt, @NotNull OffsetDateTime endsAt) {}
    public record EntryRequest(@NotNull Long targetUserId, Long targetFursonaId) {}
}
