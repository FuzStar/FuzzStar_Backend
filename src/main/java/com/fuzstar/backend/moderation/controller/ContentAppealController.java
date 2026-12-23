package com.fuzstar.backend.moderation.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.mapper.ContentAppealMapper;
import com.fuzstar.backend.moderation.model.ContentAppeal;
import com.fuzstar.backend.moderation.service.AuditLogService;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@Tag(name = "Content Moderation Appeals")
public class ContentAppealController {

    private final ContentAppealMapper appealMapper;
    private final ArtworkMapper artworkMapper;
    private final CommentMapper commentMapper;
    private final NotificationService notificationService;
    private final AuditLogService auditLogService;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;

    public ContentAppealController(ContentAppealMapper appealMapper,
                                   ArtworkMapper artworkMapper,
                                   CommentMapper commentMapper,
                                   NotificationService notificationService,
                                   AuditLogService auditLogService) {
        this.appealMapper = appealMapper;
        this.artworkMapper = artworkMapper;
        this.commentMapper = commentMapper;
        this.notificationService = notificationService;
        this.auditLogService = auditLogService;
    }

    @PostMapping("/api/v1/appeals/content")
    @RequireFeature(configKey = "feature.content_appeal.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Submit a content moderation appeal with optional original-work proof mediaIds")
    public ApiResponse<ContentAppeal> submit(@Valid @RequestBody SubmitAppealRequest req,
                                             @AuthenticationPrincipal AuthPrincipal principal) {
        String targetType = req.targetType().trim().toUpperCase();
        if (!Set.of("ARTWORK", "COMMENT").contains(targetType)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid appeal targetType");
        }
        if ("ARTWORK".equals(targetType)) {
            Artwork a = artworkMapper.selectById(req.targetId());
            if (a == null || !principal.userId().equals(a.getAuthorUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this artwork");
            }
        } else {
            Comment c = commentMapper.selectById(req.targetId());
            if (c == null || !principal.userId().equals(c.getAuthorUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this comment");
            }
        }
        List<Long> proofs = req.proofMediaIds() == null ? List.of() : req.proofMediaIds().stream()
                .filter(java.util.Objects::nonNull).distinct().limit(10).toList();
        if (mediaOwnershipGuard != null) {
            for (Long mediaId : proofs) {
                mediaOwnershipGuard.assertOwned(principal.userId(), mediaId);
            }
        }
        ContentAppeal appeal = new ContentAppeal();
        appeal.setUserId(principal.userId());
        appeal.setTargetType(targetType);
        appeal.setTargetId(req.targetId());
        appeal.setReason(req.reason().trim());
        appeal.setProofMediaIds(proofs);
        appeal.setStatus("PENDING");
        appeal.setCreatedAt(OffsetDateTime.now());
        appealMapper.insert(appeal);
        return ApiResponse.ok(appeal);
    }

    @GetMapping("/api/v1/appeals/content/mine")
    public ApiResponse<List<ContentAppeal>> listMine(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(appealMapper.selectList(new LambdaQueryWrapper<ContentAppeal>()
                .eq(ContentAppeal::getUserId, principal.userId())
                .orderByDesc(ContentAppeal::getCreatedAt)));
    }

    @GetMapping("/api/v1/admin/appeals/content")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<List<ContentAppeal>> listForAdmin(@RequestParam(defaultValue = "PENDING") String status) {
        return ApiResponse.ok(appealMapper.selectList(new LambdaQueryWrapper<ContentAppeal>()
                .eq(ContentAppeal::getStatus, status)
                .orderByAsc(ContentAppeal::getCreatedAt)
                .last("LIMIT 100")));
    }

    @PostMapping("/api/v1/admin/appeals/content/{id}/review")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    @Transactional
    public ApiResponse<ContentAppeal> review(@PathVariable Long id,
                                             @Valid @RequestBody ReviewAppealRequest req,
                                             @AuthenticationPrincipal AuthPrincipal principal) {
        ContentAppeal appeal = appealMapper.selectById(id);
        if (appeal == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Appeal not found");
        }
        if (!"PENDING".equals(appeal.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Appeal already reviewed");
        }
        OffsetDateTime now = OffsetDateTime.now();
        String status = req.approve() ? "APPROVED" : "REJECTED";
        appeal.setStatus(status);
        appeal.setReviewerId(principal.userId());
        appeal.setReviewNote(req.note() == null ? "" : req.note().trim());
        appeal.setReviewedAt(now);
        appealMapper.updateById(appeal);

        if (req.approve()) {
            if ("ARTWORK".equals(appeal.getTargetType())) {
                Artwork a = artworkMapper.selectById(appeal.getTargetId());
                if (a != null) {
                    a.setModerationStatus("APPROVED");
                    a.setUpdatedAt(now);
                    artworkMapper.updateById(a);
                }
            } else if ("COMMENT".equals(appeal.getTargetType())) {
                Comment c = commentMapper.selectById(appeal.getTargetId());
                if (c != null) {
                    c.setModerationStatus("APPROVED");
                    commentMapper.updateById(c);
                }
            }
        }
        if (notificationService != null) {
            notificationService.notifyUser(appeal.getUserId(), principal.userId(), "MODERATION",
                    appeal.getTargetType(), appeal.getTargetId(),
                    Map.of("appealId", id, "status", status, "note", appeal.getReviewNote()));
        }
        if (auditLogService != null) {
            auditLogService.record(principal.userId(), "CONTENT_APPEAL_" + status,
                    appeal.getTargetType(), appeal.getTargetId(), Map.of("appealId", id));
        }
        return ApiResponse.ok(appeal);
    }

    public record SubmitAppealRequest(
            @NotBlank @Size(max = 32) String targetType,
            @NotNull Long targetId,
            @NotBlank @Size(max = 2000) String reason,
            @Size(max = 10) List<Long> proofMediaIds
    ) {}

    public record ReviewAppealRequest(@NotNull Boolean approve, @Size(max = 2000) String note) {}
}
