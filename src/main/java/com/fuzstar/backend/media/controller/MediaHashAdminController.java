package com.fuzstar.backend.media.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.media.model.BlockedMediaHash;
import com.fuzstar.backend.media.model.MediaAsset;
import com.fuzstar.backend.media.service.MediaHashAdminService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("@rbac.hasPerm('media:moderate')")
@Tag(name = "Media Perceptual Hash Anti-Theft & Blocklist")
public class MediaHashAdminController {

    private final MediaHashAdminService service;

    public MediaHashAdminController(MediaHashAdminService service) {
        this.service = service;
    }

    @GetMapping("/media-hashes/blocked")
    public ApiResponse<List<BlockedMediaHash>> listBlocked() {
        return ApiResponse.ok(service.listBlocked());
    }

    @PostMapping("/media-hashes/blocked")
    @Operation(summary = "Add a 16-hex perceptual dHash to the image blocklist")
    public ApiResponse<BlockedMediaHash> addBlocked(@Valid @RequestBody AddHashRequest req,
                                                    @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.addBlocked(req.dhash(), req.reason(), principal.userId()));
    }

    @DeleteMapping("/media-hashes/blocked/{id}")
    public ApiResponse<Void> deleteBlocked(@PathVariable Long id) {
        service.deleteBlocked(id);
        return ApiResponse.ok();
    }

    @GetMapping("/media/similar")
    @Operation(summary = "Find uploaded images within Hamming distance threshold of a given dHash")
    public ApiResponse<List<MediaAsset>> findSimilar(@RequestParam String dhash,
                                                     @RequestParam(defaultValue = "8") int maxDistance) {
        return ApiResponse.ok(service.findSimilar(dhash, maxDistance));
    }

    public record AddHashRequest(
            @NotBlank @Pattern(regexp = "^[0-9a-fA-F]{16}$") String dhash,
            @Size(max = 500) String reason) {}
}
