package com.fuzstar.backend.security.device;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth/devices")
@Tag(name = "Device & Session Security")
public class DeviceSecurityController {

    private final DeviceSecurityService service;

    public DeviceSecurityController(DeviceSecurityService service) {
        this.service = service;
    }

    @PutMapping("/{familyId}/label")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Assign a custom friendly name to a logged-in device session")
    public ApiResponse<Map<String, Object>> label(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable String familyId,
                                                  @Valid @RequestBody LabelRequest req) {
        return ApiResponse.ok(service.labelDevice(principal.userId(), familyId, req.label()));
    }

    @PostMapping("/{familyId}/trust")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Mark or unmark a device session as trusted")
    public ApiResponse<Map<String, Object>> trust(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable String familyId,
                                                  @Valid @RequestBody TrustRequest req) {
        return ApiResponse.ok(service.trustDevice(principal.userId(), familyId, Boolean.TRUE.equals(req.trusted())));
    }

    public record LabelRequest(@NotBlank @Size(max = 120) String label) {}
    public record TrustRequest(Boolean trusted) {}
}
