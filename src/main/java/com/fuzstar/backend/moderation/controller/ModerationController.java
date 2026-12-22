package com.fuzstar.backend.moderation.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.audit.service.AuditService;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.moderation.model.Report;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.Map;

@RestController
@Tag(name = "Moderation & Reports")
public class ModerationController {

    private final ReportMapper reportMapper;
    private final AuditService auditService;
    private static final Set<String> TARGET_TYPES = Set.of("ARTWORK", "COMMENT", "FURSONA", "FURSUIT", "USER", "MEDIA");
    private static final Set<String> REASONS = Set.of(
            "NSFW_VIOLATION", "SUSPECTED_AI", "ART_THEFT", "DOXXING", "COMMERCIAL_OR_TICKET_SPAM", "OTHER");
    private static final Set<String> REPORT_STATUSES = Set.of("OPEN", "RESOLVED", "DISMISSED");

    public ModerationController(ReportMapper reportMapper, AuditService auditService) {
        this.reportMapper = reportMapper;
        this.auditService = auditService;
    }

    @PostMapping("/api/v1/reports")
    @Operation(summary = "Submit a report (supports NSFW_VIOLATION, SUSPECTED_AI, ART_THEFT, DOXXING, COMMERCIAL_OR_TICKET_SPAM)")
    public ApiResponse<Report> createReport(@Valid @RequestBody CreateReportRequest req,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        if (!TARGET_TYPES.contains(req.targetType())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid report target type");
        }
        if (!REASONS.contains(req.reason())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid report reason");
        }
        if (req.description() != null && req.description().length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Report description too long");
        }
        Report r = new Report();
        r.setReporterId(principal.userId());
        r.setTargetType(req.targetType());
        r.setTargetId(req.targetId());
        r.setReason(req.reason());
        r.setDescription(req.description() == null ? "" : req.description());
        r.setStatus("OPEN");
        r.setCreatedAt(OffsetDateTime.now());
        reportMapper.insert(r);
        auditService.record(principal.userId(), "REPORT_SUBMITTED", req.targetType(), String.valueOf(req.targetId()),
                Map.of("reportId", String.valueOf(r.getId()), "reason", req.reason()));
        return ApiResponse.ok(r);
    }

    @GetMapping("/api/v1/admin/reports")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<List<Report>> listReports(@RequestParam(defaultValue = "OPEN") String status) {
        if (!REPORT_STATUSES.contains(status)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid report status filter");
        }
        return ApiResponse.ok(reportMapper.selectList(new LambdaQueryWrapper<Report>()
                .eq(Report::getStatus, status)
                .orderByDesc(Report::getCreatedAt)));
    }

    @PostMapping("/api/v1/admin/reports/{id}/handle")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<Report> handleReport(@PathVariable Long id,
                                            @Valid @RequestBody HandleReportRequest req,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        Report r = reportMapper.selectById(id);
        if (r == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Report not found");
        }
        if (!"OPEN".equals(r.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Report has already been handled");
        }
        r.setStatus(req.resolve() ? "RESOLVED" : "DISMISSED");
        r.setResolutionNote(req.note() == null ? "" : req.note());
        r.setHandledBy(principal.userId());
        r.setHandledAt(OffsetDateTime.now());
        reportMapper.updateById(r);
        auditService.record(principal.userId(), "REPORT_HANDLED", "REPORT", String.valueOf(id),
                Map.of("status", r.getStatus()));
        return ApiResponse.ok(r);
    }

    public record CreateReportRequest(
            @NotBlank String targetType,
            @NotNull Long targetId,
            @NotBlank String reason,
            String description
    ) {}

    public record HandleReportRequest(@NotNull Boolean resolve, String note) {}
}
