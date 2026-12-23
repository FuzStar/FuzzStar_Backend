package com.fuzstar.backend.developer.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.developer.service.DeveloperPortalService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
                                               @RequestParam(defaultValue = "20") int limit) {
        developerPortalService.authenticateApiKey(apiKey, "read:artworks");
        int safe = Math.max(1, Math.min(50, limit));
        return ApiResponse.ok(artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getCreatedAt)
                .last("LIMIT " + safe)));
    }

    @GetMapping("/fursonas/{id}")
    @Operation(summary = "Get a public fursona profile (requires X-API-Key with read:fursonas)")
    public ApiResponse<Fursona> fursona(@RequestHeader("X-API-Key") String apiKey, @PathVariable Long id) {
        developerPortalService.authenticateApiKey(apiKey, "read:fursonas");
        return ApiResponse.ok(fursonaMapper.selectById(id));
    }

    @GetMapping("/conventions")
    @Operation(summary = "List public convention wiki entries (requires X-API-Key with read:conventions)")
    public ApiResponse<List<Convention>> conventions(@RequestHeader("X-API-Key") String apiKey,
                                                     @RequestParam(defaultValue = "20") int limit) {
        developerPortalService.authenticateApiKey(apiKey, "read:conventions");
        int safe = Math.max(1, Math.min(50, limit));
        return ApiResponse.ok(conventionMapper.selectList(new LambdaQueryWrapper<Convention>()
                .orderByDesc(Convention::getStartDate)
                .last("LIMIT " + safe)));
    }
}
