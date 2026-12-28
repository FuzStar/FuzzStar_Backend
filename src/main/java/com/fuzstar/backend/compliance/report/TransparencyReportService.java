package com.fuzstar.backend.compliance.report;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.compliance.copyright.mapper.CopyrightTakedownMapper;
import com.fuzstar.backend.compliance.copyright.model.CopyrightTakedown;
import com.fuzstar.backend.moderation.mapper.ContentAppealMapper;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.moderation.model.ContentAppeal;
import com.fuzstar.backend.moderation.model.Report;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class TransparencyReportService {

    private final ReportMapper reportMapper;
    private final ContentAppealMapper appealMapper;
    private final CopyrightTakedownMapper copyrightMapper;
    private final AuditLogService auditLogService;
    private final Cache<String, Map<String, Object>> reportCache = Caffeine.newBuilder()
            .maximumSize(1)
            .expireAfterWrite(Duration.ofSeconds(60))
            .build();

    public TransparencyReportService(ReportMapper reportMapper,
                                     ContentAppealMapper appealMapper,
                                     CopyrightTakedownMapper copyrightMapper,
                                     AuditLogService auditLogService) {
        this.reportMapper = reportMapper;
        this.appealMapper = appealMapper;
        this.copyrightMapper = copyrightMapper;
        this.auditLogService = auditLogService;
    }

    public Map<String, Object> report() {
        Map<String, Object> cached = reportCache.getIfPresent("latest");
        if (cached != null) {
            return cached;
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
        return data;
    }
}
