package com.fuzstar.backend.moderation.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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

@RestController
@Tag(name = "Moderation & Reports")
public class ModerationController {

    private final ReportMapper reportMapper;

    public ModerationController(ReportMapper reportMapper) {
        this.reportMapper = reportMapper;
    }

    @PostMapping("/api/v1/reports")
    @Operation(summary = "Submit a report (supports NSFW_VIOLATION, SUSPECTED_AI, ART_THEFT, DOXXING, COMMERCIAL_OR_TICKET_SPAM)")
    public ApiResponse<Report> createReport(@Valid @RequestBody CreateReportRequest req,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        Report r = new Report();
        r.setReporterId(principal.userId());
        r.setTargetType(req.targetType());
        r.setTargetId(req.targetId());
        r.setReason(req.reason());
        r.setDescription(req.description() == null ? "" : req.description());
        r.setStatus("OPEN");
        r.setCreatedAt(OffsetDateTime.now());
        reportMapper.insert(r);
        return ApiResponse.ok(r);
    }

    @GetMapping("/api/v1/admin/reports")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<List<Report>> listReports(@RequestParam(defaultValue = "OPEN") String status) {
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
        r.setStatus(req.resolve() ? "RESOLVED" : "DISMISSED");
        r.setResolutionNote(req.note() == null ? "" : req.note());
        r.setHandledBy(principal.userId());
        r.setHandledAt(OffsetDateTime.now());
        reportMapper.updateById(r);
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
