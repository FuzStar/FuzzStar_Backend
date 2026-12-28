package com.fuzstar.backend.configcenter;

import com.fuzstar.backend.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@Tag(name = "Public Bootstrap Capabilities")
public class BootstrapCapabilitiesController {

    private final BootstrapCapabilitiesService service;

    public BootstrapCapabilitiesController(BootstrapCapabilitiesService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/bootstrap")
    @Operation(summary = "Aggregated first-load bootstrap payload for React SPA (15s cache)")
    public ApiResponse<Map<String, Object>> bootstrap() {
        return ApiResponse.ok(service.bootstrap());
    }
}
