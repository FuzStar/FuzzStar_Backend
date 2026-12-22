package com.fuzstar.backend.media.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.media.model.MediaAsset;
import com.fuzstar.backend.media.service.MediaService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/media")
@Tag(name = "Media (RustFS S3)")
public class MediaController {

    private final MediaService mediaService;

    public MediaController(MediaService mediaService) {
        this.mediaService = mediaService;
    }

    @PostMapping("/upload")
    @RequireFeature(configKey = "feature.media.upload_enabled", penaltyFeature = "UPLOAD_MEDIA", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.upload_per_minute")
    @Operation(summary = "Upload image (forces EXIF/GPS strip, optional tiled watermark, private RustFS bucket)")
    public ApiResponse<MediaAsset> upload(@RequestParam("file") MultipartFile file,
                                          @RequestParam(required = false) Boolean watermark,
                                          @RequestParam(required = false) String label,
                                          @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(mediaService.uploadImage(principal.userId(), file, watermark, label));
    }

    @GetMapping("/{mediaId}/urls")
    @Operation(summary = "Get short-lived presigned display & thumbnail URLs")
    public ApiResponse<Map<String, Object>> urls(@PathVariable Long mediaId,
                                                 @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(mediaService.getPresignedUrls(mediaId, viewerId, role));
    }
}
