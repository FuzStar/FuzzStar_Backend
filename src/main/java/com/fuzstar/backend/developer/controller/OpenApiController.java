package com.fuzstar.backend.developer.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.developer.service.OpenApiService;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.model.Artwork;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/open/v1")
@Tag(name = "Open Platform Public API (X-API-Key)")
public class OpenApiController {

    private final OpenApiService openApiService;

    public OpenApiController(OpenApiService openApiService) {
        this.openApiService = openApiService;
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
        return ApiResponse.ok(openApiService.artworks(apiKey, limit, response));
    }

    @GetMapping("/fursonas/{id}")
    @Operation(summary = "Get a public fursona profile (requires X-API-Key with read:fursonas)")
    public ApiResponse<Fursona> fursona(@RequestHeader("X-API-Key") String apiKey,
                                        @PathVariable Long id,
                                        HttpServletResponse response) {
        return ApiResponse.ok(openApiService.fursona(apiKey, id, response));
    }

    @GetMapping("/conventions")
    @Operation(summary = "List public convention wiki entries (requires X-API-Key with read:conventions)")
    public ApiResponse<List<Convention>> conventions(@RequestHeader("X-API-Key") String apiKey,
                                                     @RequestParam(defaultValue = "20") int limit,
                                                     HttpServletResponse response) {
        return ApiResponse.ok(openApiService.conventions(apiKey, limit, response));
    }
}
