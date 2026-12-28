package com.fuzstar.backend.fursona.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.fursona.model.FursuitLog;
import com.fuzstar.backend.fursona.service.FursuitLogService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/fursuits/{fursuitId}/logs")
@Tag(name = "Fursuit Care & Outing Logs")
public class FursuitLogController {

    private final FursuitLogService fursuitLogService;

    public FursuitLogController(FursuitLogService fursuitLogService) {
        this.fursuitLogService = fursuitLogService;
    }

    @PostMapping
    @RequireFeature(configKey = "feature.fursuit.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Add a CARE_PRIVATE (owner-only) or OUTING_PUBLIC fursuit log entry")
    public ApiResponse<FursuitLog> addLog(@PathVariable Long fursuitId,
                                          @Valid @RequestBody CreateLogRequest req,
                                          @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(fursuitLogService.addLog(fursuitId, principal.userId(),
                req.logType(), req.title(), req.content(), req.conventionId(), req.eventDate()));
    }

    @GetMapping
    @Operation(summary = "List fursuit logs (CARE_PRIVATE logs are strictly hidden from non-owners)")
    public ApiResponse<List<FursuitLog>> listLogs(@PathVariable Long fursuitId,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(fursuitLogService.listLogs(fursuitId, viewerId, role));
    }

    public record CreateLogRequest(String logType, @NotBlank @Size(max = 120) String title,
                                   @Size(max = 5000) String content, Long conventionId, LocalDate eventDate) {}
}
