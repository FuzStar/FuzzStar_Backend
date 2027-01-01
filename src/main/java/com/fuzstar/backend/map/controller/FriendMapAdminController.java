package com.fuzstar.backend.map.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.AdminMapTakedownRequest;
import com.fuzstar.backend.map.dto.FriendPlazaDtos.AdminMapTakedownResponse;
import com.fuzstar.backend.map.service.FriendPlazaService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/community/map")
@PreAuthorize("@rbac.hasPerm('moderation:review')")
@Tag(name = "Friend Map Admin", description = "Moderation takedown controls for city map and friend plaza cards")
public class FriendMapAdminController {

    private final FriendPlazaService plazaService;

    public FriendMapAdminController(FriendPlazaService plazaService) {
        this.plazaService = plazaService;
    }

    @PostMapping("/users/{userId}/takedown")
    @Operation(summary = "Remove user from map/plaza, clear tagline/tags, and optionally suspend re-enabling")
    public ApiResponse<AdminMapTakedownResponse> takedownUser(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long userId,
            @Valid @RequestBody AdminMapTakedownRequest req
    ) {
        return ApiResponse.ok(plazaService.adminTakedownUser(
                principal.userId(), userId, req.reason(), req.suspendDays()));
    }
}
