package com.fuzstar.backend.moderation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cluster.ClusterSyncBus;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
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
import com.fuzstar.backend.risk.reputation.ReputationAndCredibilityService;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.model.Comment;
import com.fuzstar.backend.social.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ModerationService {

    private final ReportMapper reportMapper;
    private final ModerationTaskMapper taskMapper;
    private final SensitiveWordMapper wordMapper;
    private final SensitiveWordSafetyAdapter safetyAdapter;
    private final AuditLogService auditLogService;
    private final ArtworkMapper artworkMapper;
    private final CommentMapper commentMapper;
    private final MediaAssetMapper mediaMapper;
    private final NotificationService notificationService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ReputationAndCredibilityService reputationService;
    @Autowired(required = false)
    private ClusterSyncBus clusterSyncBus;
    @Autowired(required = false)
    private DynamicConfigService configService;

    public ModerationService(ReportMapper reportMapper,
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

    public Report createReport(Long reporterId, String targetType, Long targetId, String reason, String description) {
        if (reputationService != null) {
            reputationService.assertCanReport(reporterId);
        }
        if (!Set.of("ARTWORK", "COMMENT", "FURSONA", "FURSUIT", "USER", "MEDIA").contains(targetType)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid report target type");
        }
        if (!Set.of("NSFW_VIOLATION", "SUSPECTED_AI", "ART_THEFT", "DOXXING", "HARASSMENT",
                "COMMERCIAL_OR_TICKET_SPAM", "OTHER").contains(reason)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid report reason");
        }
        if (description != null && description.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Report description too long");
        }
        Report r = new Report();
        r.setReporterId(reporterId);
        r.setTargetType(targetType);
        r.setTargetId(targetId);
        r.setReason(reason);
        r.setDescription(description == null ? "" : description);
        r.setStatus("OPEN");
        r.setCreatedAt(OffsetDateTime.now());
        reportMapper.insert(r);
        if (Set.of("ARTWORK", "COMMENT", "MEDIA").contains(targetType)) {
            Long pendingCount = taskMapper.selectCount(new LambdaQueryWrapper<ModerationTask>()
                    .eq(ModerationTask::getTargetType, targetType)
                    .eq(ModerationTask::getTargetId, targetId)
                    .eq(ModerationTask::getStatus, "PENDING"));
            if (pendingCount == null || pendingCount == 0) {
                ModerationTask task = new ModerationTask();
                task.setTargetType(targetType);
                task.setTargetId(targetId);
                task.setStatus("PENDING");
                task.setReason("REPORT:" + reason);
                task.setCreatedAt(OffsetDateTime.now());
                taskMapper.insert(task);
            }
        }
        return r;
    }

    public List<Report> listReports(String status) {
        return reportMapper.selectList(new LambdaQueryWrapper<Report>()
                .eq(Report::getStatus, status)
                .orderByDesc(Report::getCreatedAt)
                .last("LIMIT 200"));
    }

    public Report handleReport(Long id, boolean resolve, String note, Long handlerId) {
        Report r = reportMapper.selectById(id);
        if (r == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Report not found");
        }
        if (!"OPEN".equals(r.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Report has already been handled");
        }
        r.setStatus(resolve ? "RESOLVED" : "DISMISSED");
        r.setResolutionNote(note == null ? "" : note);
        r.setHandledBy(handlerId);
        r.setHandledAt(OffsetDateTime.now());
        reportMapper.updateById(r);
        auditLogService.record(handlerId, "REPORT_" + r.getStatus(), "REPORT", r.getId(),
                Map.of("targetType", r.getTargetType(), "targetId", r.getTargetId(), "reason", r.getReason()), null);
        return r;
    }

    public List<ModerationTask> listTasks(String status) {
        return taskMapper.selectList(new LambdaQueryWrapper<ModerationTask>()
                .eq(ModerationTask::getStatus, status)
                .orderByAsc(ModerationTask::getCreatedAt)
                .last("LIMIT 100"));
    }

    public ModerationTask claimTask(Long id, Long moderatorId) {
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
                        .or().eq("claimed_by", moderatorId)
                        .or().lt("claimed_expires_at", now))
                .set("claimed_by", moderatorId)
                .set("claimed_expires_at", expires));
        if (updated == 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "Task is already claimed by another moderator or not pending");
        }
        task.setClaimedBy(moderatorId);
        task.setClaimedExpiresAt(expires);
        return task;
    }

    @Transactional
    public ModerationTask reviewTask(Long id, boolean approve, String note, Long reviewerId) {
        ModerationTask task = taskMapper.selectById(id);
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Moderation task not found");
        }
        if (!"PENDING".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Moderation task already reviewed");
        }
        String newStatus = approve ? "APPROVED" : "REJECTED";
        task.setStatus(newStatus);
        task.setReason(note == null ? "" : note);
        task.setReviewerId(reviewerId);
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
            notificationService.notifyUser(ownerUserId, reviewerId, "MODERATION",
                    task.getTargetType(), task.getTargetId(),
                    Map.of("status", newStatus, "note", task.getReason()));
        }
        auditLogService.record(reviewerId, "MODERATION_" + newStatus, task.getTargetType(),
                task.getTargetId(), Map.of("taskId", task.getId(), "note", task.getReason()), null);
        return task;
    }

    public List<SensitiveWord> listSensitiveWords() {
        return wordMapper.selectList(new LambdaQueryWrapper<SensitiveWord>()
                .orderByDesc(SensitiveWord::getCreatedAt)
                .last("LIMIT 200"));
    }

    public SensitiveWord addSensitiveWord(String word, String category, String rawAction, Long actorId) {
        SensitiveWord sw = new SensitiveWord();
        sw.setWord(word.trim());
        sw.setCategory(category.trim().toUpperCase());
        String action = rawAction == null ? "BLOCK" : rawAction.trim().toUpperCase();
        if (!Set.of("BLOCK", "REVIEW").contains(action)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid sensitive word action");
        }
        sw.setAction(action);
        sw.setEnabled(true);
        sw.setCreatedBy(actorId);
        sw.setCreatedAt(OffsetDateTime.now());
        wordMapper.insert(sw);
        safetyAdapter.reloadCustomWords();
        if (clusterSyncBus != null) {
            clusterSyncBus.publishSensitiveWordReload();
        }
        auditLogService.record(actorId, "SENSITIVE_WORD_ADDED", "SENSITIVE_WORD", sw.getId(),
                Map.of("category", sw.getCategory(), "action", sw.getAction()), null);
        return sw;
    }

    public void deleteSensitiveWord(Long id, Long actorId) {
        wordMapper.deleteById(id);
        safetyAdapter.reloadCustomWords();
        if (clusterSyncBus != null) {
            clusterSyncBus.publishSensitiveWordReload();
        }
        auditLogService.record(actorId, "SENSITIVE_WORD_DELETED", "SENSITIVE_WORD", id, Map.of(), null);
    }

    public List<AuditLog> listAuditLogs(String action, int limit) {
        return auditLogService.listRecent(action, limit);
    }
}
