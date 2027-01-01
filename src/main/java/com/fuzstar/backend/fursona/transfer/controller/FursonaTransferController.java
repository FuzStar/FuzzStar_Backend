package com.fuzstar.backend.fursona.transfer.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.fursona.transfer.model.FursonaOwnershipTransfer;
import com.fuzstar.backend.fursona.transfer.service.FursonaTransferService;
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
@RequestMapping("/api/v1/fursonas")
@Tag(name = "Fursona OC Ownership Transfer & Provenance Chain")
public class FursonaTransferController {

    private final FursonaTransferService service;

    public FursonaTransferController(FursonaTransferService service) {
        this.service = service;
    }

    @PostMapping("/{fursonaId}/transfers")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Initiate an OC/fursona ownership transfer to another user")
    public ApiResponse<FursonaOwnershipTransfer> initiate(@AuthenticationPrincipal AuthPrincipal principal,
                                                          @PathVariable Long fursonaId,
                                                          @Valid @RequestBody InitiateTransferRequest req) {
        return ApiResponse.ok(service.initiate(principal.userId(), fursonaId, req.toUserId(), req.reason()));
    }

    @PostMapping("/transfers/{transferId}/respond")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Accept or reject an incoming fursona ownership transfer")
    public ApiResponse<FursonaOwnershipTransfer> respond(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @PathVariable Long transferId,
                                                         @Valid @RequestBody RespondTransferRequest req) {
        return ApiResponse.ok(service.respond(principal.userId(), transferId, Boolean.TRUE.equals(req.accept())));
    }

    @GetMapping("/{fursonaId}/provenance")
    @Operation(summary = "View immutable ownership transfer provenance history for a fursona")
    public ApiResponse<List<FursonaOwnershipTransfer>> provenance(@PathVariable Long fursonaId) {
        return ApiResponse.ok(service.getProvenance(fursonaId));
    }

    public record InitiateTransferRequest(@NotNull Long toUserId, @Size(max = 500) String reason) {}
    public record RespondTransferRequest(@NotNull Boolean accept) {}
}
