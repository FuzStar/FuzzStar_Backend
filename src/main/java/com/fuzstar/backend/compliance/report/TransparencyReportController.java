package com.fuzstar.backend.compliance.report;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.compliance.copyright.mapper.CopyrightTakedownMapper;
import com.fuzstar.backend.compliance.copyright.model.CopyrightTakedown;
import com.fuzstar.backend.moderation.mapper.ContentAppealMapper;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.moderation.model.ContentAppeal;
import com.fuzstar.backend.moderation.model.Report;
import com.fuzstar.backend.moderation.service.AuditLogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/compliance")
@Tag(name = "Compliance - Transparency Report")
public class TransparencyReportController {

    private final ReportMapper reportMapper;
    private final ContentAppealMapper appealMapper;
    private final CopyrightTakedownMapper copyrightMapper;
    private final AuditLogService auditLogService;
    private final Cache<String, Map<String, Object>> reportCache = Caffeine.newBuilder()
            .maximumSize(1)
            .expireAfterWrite(Duration.ofSeconds(60))
            .build();

    public TransparencyReportController(ReportMapper reportMapper,
                                        ContentAppealMapper appealMapper,
                                        CopyrightTakedownMapper copyrightMapper,
                                        AuditLogService auditLogService) {
        this.reportMapper = reportMapper;
        this.appealMapper = appealMapper;
        this.copyrightMapper = copyrightMapper;
        this.auditLogService = auditLogService;
    }

    @GetMapping("/transparency-report")
    @Operation(summary = "Public anonymized community governance and compliance transparency report")
    public ApiResponse<Map<String, Object>> report() {
        Map<String, Object> cached = reportCache.getIfPresent("latest");
        if (cached != null) {
            return ApiResponse.ok(cached);
        }
        long totalReports = reportMapper.selectCount(new LambdaQueryWrapper<Report>());
        long totalAppeals = appealMapper.selectCount(new LambdaQueryWrapper<ContentAppeal>());
        long approvedAppeals = appealMapper.selectCount(new LambdaQueryWrapper<ContentAppeal>()
                .eq(ContentAppeal::getStatus, "APPROVED"));
        long totalCopyrightClaims = copyrightMapper.selectCount(new LambdaQueryWrapper<CopyrightTakedown>());
        long appliedTakedowns = copyrightMapper.selectCount(new LambdaQueryWrapper<CopyrightTakedown>()
                .eq(CopyrightTakedown::getStatus, "TAKEDOWN_APPLIED"));
        long restoredCopyrights = copyrightMapper.selectCount(new LambdaQueryWrapper<CopyrightTakedown>()
                .eq(CopyrightTakedown::getStatus, "RESTORED"));

        Map<String, Object> auditIntegrity = auditLogService.verifyChain();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("generatedAt", Instant.now().toString());
        data.put("totalReports", totalReports);
        data.put("totalAppeals", totalAppeals);
        data.put("approvedAppeals", approvedAppeals);
        data.put("totalCopyrightClaims", totalCopyrightClaims);
        data.put("appliedCopyrightTakedowns", appliedTakedowns);
        data.put("restoredAfterCounterNotice", restoredCopyrights);
        data.put("auditChainValid", auditIntegrity.get("valid"));
        reportCache.put("latest", Map.copyOf(data));
        return ApiResponse.ok(data);
    }
}
