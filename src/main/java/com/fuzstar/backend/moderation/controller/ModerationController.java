package com.fuzstar.backend.moderation.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.moderation.model.AuditLog;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.model.Report;
import com.fuzstar.backend.moderation.model.SensitiveWord;
import com.fuzstar.backend.moderation.service.ModerationService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Tag(name = "Moderation, Tasks, Sensitive Words & Audit")
public class ModerationController {

    private final ModerationService moderationService;

    public ModerationController(ModerationService moderationService) {
        this.moderationService = moderationService;
    }

    @PostMapping("/api/v1/reports")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Submit a report (supports NSFW_VIOLATION, SUSPECTED_AI, ART_THEFT, DOXXING, COMMERCIAL_OR_TICKET_SPAM)")
    public ApiResponse<ReportSubmissionResponse> createReport(@Valid @RequestBody CreateReportRequest req,
                                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(ReportSubmissionResponse.from(moderationService.createReport(
                principal.userId(), req.targetType(), req.targetId(), req.reason(), req.description())));
    }

    /** Reporter-facing report receipt: never exposes internal handledBy or resolutionNote. */
    public record ReportSubmissionResponse(Long id,
                                           String targetType,
                                           Long targetId,
                                           String reason,
                                           String status,
                                           java.time.OffsetDateTime createdAt) {
        public static ReportSubmissionResponse from(Report r) {
            return new ReportSubmissionResponse(r.getId(), r.getTargetType(), r.getTargetId(),
                    r.getReason(), r.getStatus(), r.getCreatedAt());
        }
    }

    @GetMapping("/api/v1/admin/reports")
    @PreAuthorize("@rbac.hasPerm('moderation:review')")
    public ApiResponse<List<Report>> listReports(@RequestParam(defaultValue = "OPEN") String status) {
        return ApiResponse.ok(moderationService.listReports(status));
    }

    @PostMapping("/api/v1/admin/reports/{id}/handle")
    @PreAuthorize("@rbac.hasPerm('moderation:review')")
    public ApiResponse<Report> handleReport(@PathVariable Long id,
                                            @Valid @RequestBody HandleReportRequest req,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(moderationService.handleReport(
                id, Boolean.TRUE.equals(req.resolve()), req.note(), principal.userId()));
    }

    @GetMapping("/api/v1/admin/moderation/tasks")
    @PreAuthorize("@rbac.hasPerm('moderation:review')")
    @Operation(summary = "List moderation tasks queue (PENDING / APPROVED / REJECTED)")
    public ApiResponse<List<ModerationTask>> listTasks(@RequestParam(defaultValue = "PENDING") String status) {
        return ApiResponse.ok(moderationService.listTasks(status));
    }

    @PostMapping("/api/v1/admin/moderation/tasks/{id}/claim")
    @PreAuthorize("@rbac.hasPerm('moderation:review')")
    @Operation(summary = "Atomically claim a pending moderation task to prevent double review")
    public ApiResponse<ModerationTask> claimTask(@PathVariable Long id,
                                                 @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(moderationService.claimTask(id, principal.userId()));
    }

    @PostMapping("/api/v1/admin/moderation/tasks/{id}/review")
    @PreAuthorize("@rbac.hasPerm('moderation:review')")
    @Operation(summary = "Approve or reject a moderation task and update target entity status")
    public ApiResponse<ModerationTask> reviewTask(@PathVariable Long id,
                                                  @Valid @RequestBody ReviewTaskRequest req,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(moderationService.reviewTask(
                id, Boolean.TRUE.equals(req.approve()), req.note(), principal.userId()));
    }

    @GetMapping("/api/v1/admin/sensitive-words")
    @PreAuthorize("@rbac.hasPerm('moderation:review')")
    public ApiResponse<List<SensitiveWord>> listSensitiveWords() {
        return ApiResponse.ok(moderationService.listSensitiveWords());
    }

    @PostMapping("/api/v1/admin/sensitive-words")
    @PreAuthorize("@rbac.hasPerm('moderation:review') and hasRole('ADMIN')")
    @Operation(summary = "Add a dynamic sensitive word and reload in-memory cache immediately")
    public ApiResponse<SensitiveWord> addSensitiveWord(@Valid @RequestBody AddSensitiveWordRequest req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(moderationService.addSensitiveWord(
                req.word(), req.category(), req.action(), principal.userId()));
    }

    @DeleteMapping("/api/v1/admin/sensitive-words/{id}")
    @PreAuthorize("@rbac.hasPerm('moderation:review') and hasRole('ADMIN')")
    public ApiResponse<Void> deleteSensitiveWord(@PathVariable Long id,
                                                 @AuthenticationPrincipal AuthPrincipal principal) {
        moderationService.deleteSensitiveWord(id, principal.userId());
        return ApiResponse.ok();
    }

    @GetMapping("/api/v1/admin/audit-logs")
    @PreAuthorize("@rbac.hasPerm('audit:read')")
    @Operation(summary = "List recent security and governance audit logs")
    public ApiResponse<List<AuditLog>> listAuditLogs(@RequestParam(required = false) String action,
                                                     @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(moderationService.listAuditLogs(action, limit));
    }

    public record CreateReportRequest(
            @NotBlank String targetType,
            @NotNull Long targetId,
            @NotBlank String reason,
            String description
    ) {}

    public record HandleReportRequest(@NotNull Boolean resolve, String note) {}
    public record ReviewTaskRequest(@NotNull Boolean approve, String note) {}
    public record AddSensitiveWordRequest(@NotBlank @Size(max = 100) String word,
                                          @NotBlank @Size(max = 32) String category,
                                          @Size(max = 16) String action) {}
}
