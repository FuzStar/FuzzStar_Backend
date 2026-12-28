package com.fuzstar.backend.world.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.world.model.World;
import com.fuzstar.backend.world.model.WorldFursona;
import com.fuzstar.backend.world.service.WorldService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/worlds")
@Tag(name = "Worlds (Lore Universes)")
public class WorldController {

    private final WorldService worldService;

    public WorldController(WorldService worldService) {
        this.worldService = worldService;
    }

    @PostMapping
    @RequireFeature(configKey = "feature.worlds.enabled", blockWhenMuted = true)
    @Operation(summary = "Create a lore world / universe")
    public ApiResponse<World> create(@Valid @RequestBody CreateWorldRequest req,
                                     @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(worldService.create(
                principal.userId(), req.slug(), req.name(), req.summary(),
                req.loreMarkdown(), req.rulesMarkdown(), req.coverMediaId(), req.visibility()));
    }

    @GetMapping
    @RequireFeature(configKey = "feature.worlds.enabled")
    public ApiResponse<List<World>> list(@RequestParam(required = false) Long ownerUserId) {
        return ApiResponse.ok(worldService.list(ownerUserId));
    }

    @GetMapping("/{slug}")
    @RequireFeature(configKey = "feature.worlds.enabled")
    public ApiResponse<Map<String, Object>> detail(@PathVariable String slug,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(worldService.detail(slug, viewerId, role));
    }

    @PostMapping("/{worldId}/fursonas")
    @RequireFeature(configKey = "feature.worlds.enabled", blockWhenMuted = true)
    public ApiResponse<WorldFursona> addFursona(@PathVariable Long worldId,
                                                @Valid @RequestBody AddFursonaRequest req,
                                                @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(worldService.addFursona(
                worldId, principal.userId(), principal.role(), req.fursonaId(), req.roleTitle()));
    }

    @PostMapping("/members/{memberId}/review")
    public ApiResponse<WorldFursona> reviewMember(@PathVariable Long memberId,
                                                  @Valid @RequestBody ReviewRequest req,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(worldService.reviewMember(memberId, principal.userId(), Boolean.TRUE.equals(req.approve())));
    }

    public record CreateWorldRequest(@NotBlank String slug, @NotBlank String name, String summary,
                                     String loreMarkdown, String rulesMarkdown, Long coverMediaId, String visibility) {}
    public record AddFursonaRequest(@NotNull Long fursonaId, String roleTitle) {}
    public record ReviewRequest(@NotNull Boolean approve) {}
}
