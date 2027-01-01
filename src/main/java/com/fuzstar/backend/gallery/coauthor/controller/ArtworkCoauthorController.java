package com.fuzstar.backend.gallery.coauthor.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.gallery.coauthor.model.ArtworkCoauthor;
import com.fuzstar.backend.gallery.coauthor.service.ArtworkCoauthorService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/artworks")
@Tag(name = "Artwork Co-Authors (Multi-Creator Collaboration)")
public class ArtworkCoauthorController {

    private final ArtworkCoauthorService service;

    public ArtworkCoauthorController(ArtworkCoauthorService service) {
        this.service = service;
    }

    @PostMapping("/{artworkId}/collab-credits")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Invite a co-author to credit on a collaborative artwork")
    public ApiResponse<ArtworkCoauthor> invite(@AuthenticationPrincipal AuthPrincipal principal,
                                               @PathVariable Long artworkId,
                                               @Valid @RequestBody InviteRequest req) {
        return ApiResponse.ok(service.invite(principal.userId(), artworkId, req.coauthorUserId(), req.roleLabel()));
    }

    @PostMapping("/collab-credits/{inviteId}/respond")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Accept or decline a co-author credit invitation")
    public ApiResponse<ArtworkCoauthor> respond(@AuthenticationPrincipal AuthPrincipal principal,
                                                @PathVariable Long inviteId,
                                                @Valid @RequestBody RespondRequest req) {
        return ApiResponse.ok(service.respond(principal.userId(), inviteId, Boolean.TRUE.equals(req.accept())));
    }

    @GetMapping("/{artworkId}/collab-credits")
    @Operation(summary = "List confirmed co-authors on an artwork")
    public ApiResponse<List<ArtworkCoauthor>> listConfirmed(@PathVariable Long artworkId) {
        return ApiResponse.ok(service.listConfirmed(artworkId));
    }

    public record InviteRequest(@NotNull Long coauthorUserId, @Size(max = 64) String roleLabel) {}
    public record RespondRequest(@NotNull Boolean accept) {}
}
