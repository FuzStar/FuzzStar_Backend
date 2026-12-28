package com.fuzstar.backend.moderation.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.cluster.ClusterSyncBus;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.media.mapper.MediaAssetMapper;
import com.fuzstar.backend.media.model.MediaAsset;
import com.fuzstar.backend.moderation.mapper.ModerationTaskMapper;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.moderation.mapper.SensitiveWordMapper;
import com.fuzstar.backend.moderation.model.AuditLog;
import com.fuzstar.backend.moderation.model.ModerationTask;
import com.fuzstar.backend.moderation.model.Report;
import com.fuzstar.backend.moderation.model.SensitiveWord;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.model.Comment;
import com.fuzstar.backend.social.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@Tag(name = "Moderation, Tasks, Sensitive Words & Audit")
public class ModerationController {

    private final ReportMapper reportMapper;
    private final ModerationTaskMapper taskMapper;
    private final SensitiveWordMapper wordMapper;
    private final SensitiveWordSafetyAdapter safetyAdapter;
    private final AuditLogService auditLogService;
    private final ArtworkMapper artworkMapper;
    private final CommentMapper commentMapper;
    private final MediaAssetMapper mediaMapper;
    private final NotificationService notificationService;
    @Autowired(required = false)
    private ClusterSyncBus clusterSyncBus;
    @Autowired(required = false)
    private DynamicConfigService configService;

    public ModerationController(ReportMapper reportMapper,
                                ModerationTaskMapper taskMapper,
                                SensitiveWordMapper wordMapper,
                                SensitiveWordSafetyAdapter safetyAdapter,
                                AuditLogService auditLogService,
                                ArtworkMapper artworkMapper,
                                CommentMapper commentMapper,
                                MediaAssetMapper mediaMapper,
                                NotificationService notificationService) {
        this.reportMapper = reportMapper;
        this.taskMapper = taskMapper;
        this.wordMapper = wordMapper;
        this.safetyAdapter = safetyAdapter;
        this.auditLogService = auditLogService;
        this.artworkMapper = artworkMapper;
        this.commentMapper = commentMapper;
        this.mediaMapper = mediaMapper;
        this.notificationService = notificationService;
    }

    @PostMapping("/api/v1/reports")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Submit a report (supports NSFW_VIOLATION, SUSPECTED_AI, ART_THEFT, DOXXING, COMMERCIAL_OR_TICKET_SPAM)")
    public ApiResponse<Report> createReport(@Valid @RequestBody CreateReportRequest req,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        if (!Set.of("ARTWORK", "COMMENT", "FURSONA", "FURSUIT", "USER", "MEDIA").contains(req.targetType())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid report target type");
        }
        if (!Set.of("NSFW_VIOLATION", "SUSPECTED_AI", "ART_THEFT", "DOXXING", "HARASSMENT", "COMMERCIAL_OR_TICKET_SPAM", "OTHER").contains(req.reason())) {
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
        if (Set.of("ARTWORK", "COMMENT", "MEDIA").contains(req.targetType())) {
            Long pendingCount = taskMapper.selectCount(new LambdaQueryWrapper<ModerationTask>()
                    .eq(ModerationTask::getTargetType, req.targetType())
                    .eq(ModerationTask::getTargetId, req.targetId())
                    .eq(ModerationTask::getStatus, "PENDING"));
            if (pendingCount == null || pendingCount == 0) {
                ModerationTask task = new ModerationTask();
                task.setTargetType(req.targetType());
                task.setTargetId(req.targetId());
                task.setStatus("PENDING");
                task.setReason("REPORT:" + req.reason());
                task.setCreatedAt(OffsetDateTime.now());
                taskMapper.insert(task);
            }
        }
        return ApiResponse.ok(r);
    }

    @GetMapping("/api/v1/admin/reports")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<List<Report>> listReports(@RequestParam(defaultValue = "OPEN") String status) {
        return ApiResponse.ok(reportMapper.selectList(new LambdaQueryWrapper<Report>()
                .eq(Report::getStatus, status)
                .orderByDesc(Report::getCreatedAt)
                .last("LIMIT 200")));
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
        auditLogService.record(principal.userId(), "REPORT_" + r.getStatus(), "REPORT", r.getId(),
                Map.of("targetType", r.getTargetType(), "targetId", r.getTargetId(), "reason", r.getReason()), null);
        return ApiResponse.ok(r);
    }

    @GetMapping("/api/v1/admin/moderation/tasks")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    @Operation(summary = "List moderation tasks queue (PENDING / APPROVED / REJECTED)")
    public ApiResponse<List<ModerationTask>> listTasks(@RequestParam(defaultValue = "PENDING") String status) {
        return ApiResponse.ok(taskMapper.selectList(new LambdaQueryWrapper<ModerationTask>()
                .eq(ModerationTask::getStatus, status)
                .orderByAsc(ModerationTask::getCreatedAt)
                .last("LIMIT 100")));
    }

    @PostMapping("/api/v1/admin/moderation/tasks/{id}/claim")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    @Operation(summary = "Atomically claim a pending moderation task to prevent double review")
    public ApiResponse<ModerationTask> claimTask(@PathVariable Long id,
                                                 @AuthenticationPrincipal AuthPrincipal principal) {
        ModerationTask task = taskMapper.selectById(id);
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Moderation task not found");
        }
        int ttlMinutes = 10;
        if (configService != null) {
            try {
                ttlMinutes = Math.max(1, configService.getInt("moderation.task.claim_ttl_minutes"));
            } catch (Exception ignored) {
                ttlMinutes = 10;
            }
        }
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime expires = now.plusMinutes(ttlMinutes);
        int updated = taskMapper.update(null, new UpdateWrapper<ModerationTask>()
                .eq("id", id)
                .eq("status", "PENDING")
                .and(w -> w.isNull("claimed_by")
                        .or().eq("claimed_by", principal.userId())
                        .or().lt("claimed_expires_at", now))
                .set("claimed_by", principal.userId())
                .set("claimed_expires_at", expires));
        if (updated == 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "Task is already claimed by another moderator or not pending");
        }
        task.setClaimedBy(principal.userId());
        task.setClaimedExpiresAt(expires);
        return ApiResponse.ok(task);
    }

    @PostMapping("/api/v1/admin/moderation/tasks/{id}/review")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    @Transactional
    @Operation(summary = "Approve or reject a moderation task and update target entity status")
    public ApiResponse<ModerationTask> reviewTask(@PathVariable Long id,
                                                  @Valid @RequestBody ReviewTaskRequest req,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        ModerationTask task = taskMapper.selectById(id);
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Moderation task not found");
        }
        if (!"PENDING".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Moderation task already reviewed");
        }
        String newStatus = req.approve() ? "APPROVED" : "REJECTED";
        task.setStatus(newStatus);
        task.setReason(req.note() == null ? "" : req.note());
        task.setReviewerId(principal.userId());
        task.setReviewedAt(OffsetDateTime.now());
        taskMapper.updateById(task);

        Long ownerUserId = null;
        if ("ARTWORK".equals(task.getTargetType())) {
            Artwork a = artworkMapper.selectById(task.getTargetId());
            if (a != null) {
                a.setModerationStatus(newStatus);
                a.setUpdatedAt(OffsetDateTime.now());
                artworkMapper.updateById(a);
                ownerUserId = a.getAuthorUserId();
            }
        } else if ("COMMENT".equals(task.getTargetType())) {
            Comment c = commentMapper.selectById(task.getTargetId());
            if (c != null) {
                c.setModerationStatus(newStatus);
                commentMapper.updateById(c);
                ownerUserId = c.getAuthorUserId();
            }
        } else if ("MEDIA".equals(task.getTargetType())) {
            MediaAsset m = mediaMapper.selectById(task.getTargetId());
            if (m != null) {
                m.setModerationStatus(newStatus);
                mediaMapper.updateById(m);
                ownerUserId = m.getOwnerUserId();
            }
        }

        if (ownerUserId != null) {
            notificationService.notifyUser(ownerUserId, principal.userId(), "MODERATION",
                    task.getTargetType(), task.getTargetId(),
                    Map.of("status", newStatus, "note", task.getReason()));
        }
        auditLogService.record(principal.userId(), "MODERATION_" + newStatus, task.getTargetType(),
                task.getTargetId(), Map.of("taskId", task.getId(), "note", task.getReason()), null);
        return ApiResponse.ok(task);
    }

    @GetMapping("/api/v1/admin/sensitive-words")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<List<SensitiveWord>> listSensitiveWords() {
        return ApiResponse.ok(wordMapper.selectList(new LambdaQueryWrapper<SensitiveWord>()
                .orderByDesc(SensitiveWord::getCreatedAt)
                .last("LIMIT 200")));
    }

    @PostMapping("/api/v1/admin/sensitive-words")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Add a dynamic sensitive word and reload in-memory cache immediately")
    public ApiResponse<SensitiveWord> addSensitiveWord(@Valid @RequestBody AddSensitiveWordRequest req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        SensitiveWord sw = new SensitiveWord();
        sw.setWord(req.word().trim());
        sw.setCategory(req.category().trim().toUpperCase());
        String action = req.action() == null ? "BLOCK" : req.action().trim().toUpperCase();
        if (!Set.of("BLOCK", "REVIEW").contains(action)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid sensitive word action");
        }
        sw.setAction(action);
        sw.setEnabled(true);
        sw.setCreatedBy(principal.userId());
        sw.setCreatedAt(OffsetDateTime.now());
        wordMapper.insert(sw);
        safetyAdapter.reloadCustomWords();
        if (clusterSyncBus != null) {
            clusterSyncBus.publishSensitiveWordReload();
        }
        auditLogService.record(principal.userId(), "SENSITIVE_WORD_ADDED", "SENSITIVE_WORD", sw.getId(),
                Map.of("category", sw.getCategory(), "action", sw.getAction()), null);
        return ApiResponse.ok(sw);
    }

    @DeleteMapping("/api/v1/admin/sensitive-words/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> deleteSensitiveWord(@PathVariable Long id,
                                                 @AuthenticationPrincipal AuthPrincipal principal) {
        wordMapper.deleteById(id);
        safetyAdapter.reloadCustomWords();
        if (clusterSyncBus != null) {
            clusterSyncBus.publishSensitiveWordReload();
        }
        auditLogService.record(principal.userId(), "SENSITIVE_WORD_DELETED", "SENSITIVE_WORD", id, Map.of(), null);
        return ApiResponse.ok();
    }

    @GetMapping("/api/v1/admin/audit-logs")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List recent security and governance audit logs")
    public ApiResponse<List<AuditLog>> listAuditLogs(@RequestParam(required = false) String action,
                                                     @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(auditLogService.listRecent(action, limit));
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
