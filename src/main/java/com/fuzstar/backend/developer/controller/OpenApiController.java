package com.fuzstar.backend.developer.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.developer.model.DeveloperApiKey;
import com.fuzstar.backend.developer.service.DeveloperApiKeyRateLimiter;
import com.fuzstar.backend.developer.service.DeveloperPortalService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/open/v1")
@Tag(name = "Open Platform Public API (X-API-Key)")
public class OpenApiController {

    private final DeveloperPortalService developerPortalService;
    private final ArtworkMapper artworkMapper;
    private final FursonaMapper fursonaMapper;
    private final ConventionMapper conventionMapper;
    @Autowired(required = false)
    private DeveloperApiKeyRateLimiter rateLimiter;

    public OpenApiController(DeveloperPortalService developerPortalService,
                             ArtworkMapper artworkMapper,
                             FursonaMapper fursonaMapper,
                             ConventionMapper conventionMapper) {
        this.developerPortalService = developerPortalService;
        this.artworkMapper = artworkMapper;
        this.fursonaMapper = fursonaMapper;
        this.conventionMapper = conventionMapper;
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        return ApiResponse.ok(Map.of("status", "UP", "apiVersion", "v1", "timestamp", Instant.now().toString()));
    }

    @GetMapping("/artworks")
    @Operation(summary = "List public published artworks (requires X-API-Key with read:artworks)")
    public ApiResponse<List<Artwork>> artworks(@RequestHeader("X-API-Key") String apiKey,
                                               @RequestParam(defaultValue = "20") int limit,
                                               HttpServletResponse response) {
        DeveloperApiKey key = developerPortalService.authenticateApiKey(apiKey, "read:artworks");
        applyRateLimitHeaders(key, response);
        int safe = Math.max(1, Math.min(50, limit));
        return ApiResponse.ok(artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getCreatedAt)
                .last("LIMIT " + safe)));
    }

    @GetMapping("/fursonas/{id}")
    @Operation(summary = "Get a public fursona profile (requires X-API-Key with read:fursonas)")
    public ApiResponse<Fursona> fursona(@RequestHeader("X-API-Key") String apiKey,
                                        @PathVariable Long id,
                                        HttpServletResponse response) {
        DeveloperApiKey key = developerPortalService.authenticateApiKey(apiKey, "read:fursonas");
        applyRateLimitHeaders(key, response);
        Fursona f = fursonaMapper.selectById(id);
        if (f == null || f.getDeletedAt() != null || !"PUBLIC".equalsIgnoreCase(f.getVisibility())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Public fursona not found");
        }
        return ApiResponse.ok(f);
    }

    @GetMapping("/conventions")
    @Operation(summary = "List public convention wiki entries (requires X-API-Key with read:conventions)")
    public ApiResponse<List<Convention>> conventions(@RequestHeader("X-API-Key") String apiKey,
                                                     @RequestParam(defaultValue = "20") int limit,
                                                     HttpServletResponse response) {
        DeveloperApiKey key = developerPortalService.authenticateApiKey(apiKey, "read:conventions");
        applyRateLimitHeaders(key, response);
        int safe = Math.max(1, Math.min(50, limit));
        return ApiResponse.ok(conventionMapper.selectList(new LambdaQueryWrapper<Convention>()
                .eq(Convention::getStatus, "PUBLISHED")
                .orderByDesc(Convention::getStartDate)
                .last("LIMIT " + safe)));
    }

    private void applyRateLimitHeaders(DeveloperApiKey key, HttpServletResponse response) {
        if (rateLimiter == null || response == null || key == null) {
            return;
        }
        int limit = key.getRateLimitPerMin() == null ? 60 : key.getRateLimitPerMin();
        DeveloperApiKeyRateLimiter.RateLimitResult res = rateLimiter.consume(key.getId(), limit);
        response.setHeader("X-RateLimit-Limit", String.valueOf(res.limit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(res.remaining()));
    }
}
