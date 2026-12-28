package com.fuzstar.backend.compliance.report;

import com.fuzstar.backend.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/compliance")
@Tag(name = "Compliance - Transparency Report")
public class TransparencyReportController {

    private final TransparencyReportService service;

    public TransparencyReportController(TransparencyReportService service) {
        this.service = service;
    }

    @GetMapping("/transparency-report")
    @Operation(summary = "Public anonymized community governance and compliance transparency report")
    public ApiResponse<Map<String, Object>> report() {
        return ApiResponse.ok(service.report());
    }
}
