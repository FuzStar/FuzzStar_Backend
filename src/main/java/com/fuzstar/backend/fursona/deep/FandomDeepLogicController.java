package com.fuzstar.backend.fursona.deep;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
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

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Fandom Deep Logic (OC Rules/Relations & Photo Tag Disputes)")
public class FandomDeepLogicController {

    private final FandomDeepLogicService service;

    public FandomDeepLogicController(FandomDeepLogicService service) {
        this.service = service;
    }

    @PutMapping("/fursonas/{fursonaId}/rules")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Update OC ownership/retransfer/derivative policy rules")
    public ApiResponse<Map<String, Object>> updateRules(@AuthenticationPrincipal AuthPrincipal principal,
                                                        @PathVariable Long fursonaId,
                                                        @Valid @RequestBody RulesRequest req) {
        return ApiResponse.ok(service.updateFursonaRules(principal.userId(), fursonaId,
                req.allowRetransfer(), req.nonCommercialOnly(), req.derivativePolicy()));
    }

    @PostMapping("/fursonas/{fursonaId}/relations")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Add a relation edge (CP/FAMILY/FRIEND/RIVAL/SAME_WORLD) between fursonas")
    public ApiResponse<Map<String, Object>> addRelation(@AuthenticationPrincipal AuthPrincipal principal,
                                                        @PathVariable Long fursonaId,
                                                        @Valid @RequestBody RelationRequest req) {
        return ApiResponse.ok(service.addRelation(principal.userId(), fursonaId,
                req.relatedFursonaId(), req.relationType(), req.note()));
    }

    @GetMapping("/fursonas/{fursonaId}/relations")
    @Operation(summary = "List relationship graph edges for a fursona")
    public ApiResponse<List<Map<String, Object>>> listRelations(@PathVariable Long fursonaId) {
        return ApiResponse.ok(service.listRelations(fursonaId));
    }

    @PostMapping("/artworks/{artworkId}/tag-disputes")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Submit a 'not me' or privacy/minor blur dispute for a photo tag")
    public ApiResponse<Map<String, Object>> submitDispute(@AuthenticationPrincipal AuthPrincipal principal,
                                                          @PathVariable Long artworkId,
                                                          @Valid @RequestBody DisputeRequest req) {
        return ApiResponse.ok(service.submitPhotoTagDispute(principal.userId(), artworkId,
                req.fursonaId(), req.disputeType(), req.reason()));
    }

    @PostMapping("/admin/fursonas/transfers/{transferId}/freeze")
    @PreAuthorize("@rbac.hasPerm('moderation:review')")
    @Operation(summary = "Admin/Mod: freeze or unfreeze a disputed fursona transfer")
    public ApiResponse<Map<String, Object>> freezeTransfer(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @PathVariable Long transferId,
                                                           @Valid @RequestBody FreezeRequest req) {
        return ApiResponse.ok(service.freezeTransfer(principal.userId(), transferId,
                Boolean.TRUE.equals(req.frozen()), req.reason()));
    }

    @PostMapping("/admin/photo-tag-disputes/{disputeId}/resolve")
    @PreAuthorize("@rbac.hasPerm('moderation:review')")
    @Operation(summary = "Admin/Mod: resolve or reject a photo tag privacy dispute")
    public ApiResponse<Map<String, Object>> resolveDispute(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @PathVariable Long disputeId,
                                                           @Valid @RequestBody ResolveRequest req) {
        return ApiResponse.ok(service.resolvePhotoTagDispute(principal.userId(), disputeId,
                Boolean.TRUE.equals(req.approve()), req.note()));
    }

    public record RulesRequest(Boolean allowRetransfer, Boolean nonCommercialOnly, @Size(max = 48) String derivativePolicy) {}
    public record RelationRequest(@NotNull Long relatedFursonaId, @NotBlank @Size(max = 32) String relationType, @Size(max = 300) String note) {}
    public record DisputeRequest(Long fursonaId, @NotBlank @Size(max = 32) String disputeType, @Size(max = 500) String reason) {}
    public record FreezeRequest(@NotNull Boolean frozen, @Size(max = 500) String reason) {}
    public record ResolveRequest(@NotNull Boolean approve, @Size(max = 500) String note) {}
}
