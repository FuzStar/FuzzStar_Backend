package com.fuzstar.backend.identity;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.identity.model.DataExportJob;
import com.fuzstar.backend.identity.service.DataExportService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@Tag(name = "Personal Data Export (PIPL Compliance)")
public class DataExportController {

    private final DataExportService dataExportService;

    public DataExportController(DataExportService dataExportService) {
        this.dataExportService = dataExportService;
    }

    @GetMapping("/api/v1/account/data-export")
    @RateLimit(configKey = "ratelimit.default_per_minute")
    @Operation(summary = "Export current user's personal data archive (JSON; excludes password/phone hashes)")
    public ApiResponse<Map<String, Object>> export(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(dataExportService.export(principal.userId()));
    }

    @PostMapping("/api/v1/account/data-export/async")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Create an async ZIP personal data export archive uploaded to private S3")
    public ApiResponse<DataExportJob> createAsyncExport(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(dataExportService.createAsyncExport(principal.userId()));
    }

    @GetMapping("/api/v1/account/data-export/jobs/{jobId}")
    @Operation(summary = "Get async data export job status and presigned download URL")
    public ApiResponse<Map<String, Object>> getAsyncExportJob(@AuthenticationPrincipal AuthPrincipal principal,
                                                              @PathVariable Long jobId) {
        return ApiResponse.ok(dataExportService.getAsyncExportJob(principal.userId(), jobId));
    }
}
