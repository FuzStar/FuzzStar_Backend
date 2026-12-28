package com.fuzstar.backend.moderation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.mapper.ContentAppealMapper;
import com.fuzstar.backend.moderation.model.ContentAppeal;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.model.Comment;
import com.fuzstar.backend.social.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ContentAppealService {

    private final ContentAppealMapper appealMapper;
    private final ArtworkMapper artworkMapper;
    private final CommentMapper commentMapper;
    private final NotificationService notificationService;
    private final AuditLogService auditLogService;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;

    public ContentAppealService(ContentAppealMapper appealMapper,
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

    public ContentAppeal submit(Long userId, String rawTargetType, Long targetId, String reason,
                                List<Long> proofMediaIds) {
        String targetType = rawTargetType.trim().toUpperCase();
        if (!Set.of("ARTWORK", "COMMENT").contains(targetType)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid appeal targetType");
        }
        if ("ARTWORK".equals(targetType)) {
            Artwork a = artworkMapper.selectById(targetId);
            if (a == null || !userId.equals(a.getAuthorUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this artwork");
            }
        } else {
            Comment c = commentMapper.selectById(targetId);
            if (c == null || !userId.equals(c.getAuthorUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this comment");
            }
        }
        List<Long> proofs = proofMediaIds == null ? List.of() : proofMediaIds.stream()
                .filter(Objects::nonNull).distinct().limit(10).toList();
        if (mediaOwnershipGuard != null) {
            for (Long mediaId : proofs) {
                mediaOwnershipGuard.assertOwned(userId, mediaId);
            }
        }
        ContentAppeal appeal = new ContentAppeal();
        appeal.setUserId(userId);
        appeal.setTargetType(targetType);
        appeal.setTargetId(targetId);
        appeal.setReason(reason.trim());
        appeal.setProofMediaIds(proofs);
        appeal.setStatus("PENDING");
        appeal.setCreatedAt(OffsetDateTime.now());
        appealMapper.insert(appeal);
        return appeal;
    }

    public List<ContentAppeal> listMine(Long userId) {
        return appealMapper.selectList(new LambdaQueryWrapper<ContentAppeal>()
                .eq(ContentAppeal::getUserId, userId)
                .orderByDesc(ContentAppeal::getCreatedAt));
    }

    public List<ContentAppeal> listForAdmin(String status) {
        return appealMapper.selectList(new LambdaQueryWrapper<ContentAppeal>()
                .eq(ContentAppeal::getStatus, status)
                .orderByAsc(ContentAppeal::getCreatedAt)
                .last("LIMIT 100"));
    }

    @Transactional
    public ContentAppeal review(Long id, boolean approve, String note, Long reviewerId) {
        ContentAppeal appeal = appealMapper.selectById(id);
        if (appeal == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Appeal not found");
        }
        if (!"PENDING".equals(appeal.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Appeal already reviewed");
        }
        OffsetDateTime now = OffsetDateTime.now();
        String status = approve ? "APPROVED" : "REJECTED";
        appeal.setStatus(status);
        appeal.setReviewerId(reviewerId);
        appeal.setReviewNote(note == null ? "" : note.trim());
        appeal.setReviewedAt(now);
        appealMapper.updateById(appeal);

        if (approve) {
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
            notificationService.notifyUser(appeal.getUserId(), reviewerId, "MODERATION",
                    appeal.getTargetType(), appeal.getTargetId(),
                    Map.of("appealId", id, "status", status, "note", appeal.getReviewNote()));
        }
        if (auditLogService != null) {
            auditLogService.record(reviewerId, "CONTENT_APPEAL_" + status,
                    appeal.getTargetType(), appeal.getTargetId(), Map.of("appealId", id));
        }
        return appeal;
    }
}
