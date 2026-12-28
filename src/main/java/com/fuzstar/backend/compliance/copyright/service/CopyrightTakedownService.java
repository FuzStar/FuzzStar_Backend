package com.fuzstar.backend.compliance.copyright.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.compliance.copyright.mapper.CopyrightTakedownMapper;
import com.fuzstar.backend.compliance.copyright.model.CopyrightTakedown;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.model.Comment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class CopyrightTakedownService {

    private final CopyrightTakedownMapper mapper;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    @Autowired(required = false)
    private ArtworkMapper artworkMapper;
    @Autowired(required = false)
    private FursonaMapper fursonaMapper;
    @Autowired(required = false)
    private FursuitMapper fursuitMapper;
    @Autowired(required = false)
    private CommentMapper commentMapper;

    public CopyrightTakedownService(CopyrightTakedownMapper mapper,
                                    DynamicConfigService configService,
                                    AuditLogService auditLogService) {
        this.mapper = mapper;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public CopyrightTakedown submitClaim(Long claimantUserId,
                                       String claimantName,
                                       String claimantContact,
                                       String targetType,
                                       Long targetId,
                                       String originalWorkUrl,
                                       List<Long> proofMediaIds,
                                       String statement) {
        if (!configService.getBoolean("compliance.copyright.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Copyright takedown workflow is disabled");
        }
        String target = requireText(targetType, "targetType").trim().toUpperCase(Locale.ROOT);
        if (!List.of("ARTWORK", "FURSONA", "FURSUIT", "COMMENT").contains(target)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported targetType");
        }
        if (targetId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetId is required");
        }
        String url = originalWorkUrl == null ? "" : originalWorkUrl.trim();
        if (!url.isEmpty() && !url.matches("^https?://\\S{1,500}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "originalWorkUrl must be an http(s) URL");
        }
        if (proofMediaIds != null && proofMediaIds.size() > 10) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many proof media items");
        }
        CopyrightTakedown row = new CopyrightTakedown();
        row.setClaimantUserId(claimantUserId);
        row.setClaimantName(requireText(claimantName, "claimantName").trim());
        row.setClaimantContact(requireText(claimantContact, "claimantContact").trim());
        row.setTargetType(target);
        row.setTargetId(targetId);
        row.setOriginalWorkUrl(url);
        row.setProofMediaIds(proofMediaIds == null ? List.of() : List.copyOf(proofMediaIds));
        row.setStatement(requireText(statement, "statement").trim());
        row.setStatus("PENDING");
        row.setReviewNote("");
        row.setCounterNoticeStatement("");
        row.setCreatedAt(OffsetDateTime.now());
        mapper.insert(row);

        if (auditLogService != null) {
            auditLogService.record(claimantUserId, "COPYRIGHT_CLAIM_SUBMITTED", row.getTargetType(), String.valueOf(targetId),
                    Map.of("claimId", String.valueOf(row.getId())));
        }
        return row;
    }

    public List<CopyrightTakedown> listClaims(String status) {
        LambdaQueryWrapper<CopyrightTakedown> q = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            q.eq(CopyrightTakedown::getStatus, status.trim().toUpperCase(Locale.ROOT));
        }
        return mapper.selectList(q.orderByDesc(CopyrightTakedown::getCreatedAt));
    }

    @Transactional
    public CopyrightTakedown reviewClaim(Long claimId, Long reviewerId, boolean approve, String note) {
        CopyrightTakedown row = mapper.selectById(claimId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Copyright claim not found");
        }
        if (!"PENDING".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Claim is already " + row.getStatus());
        }
        row.setStatus(approve ? "TAKEDOWN_APPLIED" : "REJECTED");
        row.setReviewerId(reviewerId);
        row.setReviewNote(note == null ? "" : note.trim());
        row.setReviewedAt(OffsetDateTime.now());
        mapper.updateById(row);
        if (approve) {
            applyTargetVisibility(row, true);
        }

        if (auditLogService != null) {
            auditLogService.record(reviewerId, approve ? "COPYRIGHT_TAKEDOWN_APPLIED" : "COPYRIGHT_CLAIM_REJECTED",
                    row.getTargetType(), String.valueOf(row.getTargetId()),
                    Map.of("claimId", String.valueOf(claimId)));
        }
        return row;
    }

    @Transactional
    public CopyrightTakedown submitCounterNotice(Long claimId, Long userId, String statement) {
        CopyrightTakedown row = mapper.selectById(claimId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Copyright claim not found");
        }
        if (!"TAKEDOWN_APPLIED".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Counter-notice is only allowed after takedown is applied");
        }
        String statementText = requireText(statement, "statement").trim();
        assertTargetOwnedByUploader(row, userId);
        row.setStatus("COUNTER_NOTICE_FILED");
        row.setCounterNoticeUserId(userId);
        row.setCounterNoticeStatement(statementText);
        row.setCounterNoticeAt(OffsetDateTime.now());
        mapper.updateById(row);

        if (auditLogService != null) {
            auditLogService.record(userId, "COPYRIGHT_COUNTER_NOTICE_FILED",
                    row.getTargetType(), String.valueOf(row.getTargetId()),
                    Map.of("claimId", String.valueOf(claimId)));
        }
        return row;
    }

    @Transactional
    public CopyrightTakedown restoreContent(Long claimId, Long reviewerId, String note) {
        CopyrightTakedown row = mapper.selectById(claimId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Copyright claim not found");
        }
        if (!"COUNTER_NOTICE_FILED".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Content can only be restored after a counter-notice");
        }
        row.setStatus("RESTORED");
        row.setReviewerId(reviewerId);
        row.setReviewNote(note == null ? "" : note.trim());
        row.setReviewedAt(OffsetDateTime.now());
        mapper.updateById(row);
        applyTargetVisibility(row, false);

        if (auditLogService != null) {
            auditLogService.record(reviewerId, "COPYRIGHT_CONTENT_RESTORED",
                    row.getTargetType(), String.valueOf(row.getTargetId()),
                    Map.of("claimId", String.valueOf(claimId)));
        }
        return row;
    }

    private void applyTargetVisibility(CopyrightTakedown row, boolean takedown) {
        if (row.getTargetType() == null || row.getTargetId() == null) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        switch (row.getTargetType().toUpperCase(Locale.ROOT)) {
            case "ARTWORK" -> {
                if (artworkMapper != null) {
                    Artwork art = artworkMapper.selectById(row.getTargetId());
                    if (art != null) {
                        art.setModerationStatus(takedown ? "REJECTED" : "APPROVED");
                        art.setUpdatedAt(now);
                        artworkMapper.updateById(art);
                    }
                }
            }
            case "COMMENT" -> {
                if (commentMapper != null) {
                    Comment c = commentMapper.selectById(row.getTargetId());
                    if (c != null) {
                        c.setModerationStatus(takedown ? "REJECTED" : "APPROVED");
                        commentMapper.updateById(c);
                    }
                }
            }
            case "FURSONA" -> {
                if (fursonaMapper != null) {
                    Fursona f = fursonaMapper.selectById(row.getTargetId());
                    if (f != null) {
                        f.setVisibility(takedown ? "PRIVATE" : "PUBLIC");
                        f.setUpdatedAt(now);
                        fursonaMapper.updateById(f);
                    }
                }
            }
            case "FURSUIT" -> {
                if (fursuitMapper != null) {
                    Fursuit s = fursuitMapper.selectById(row.getTargetId());
                    if (s != null) {
                        s.setVisibility(takedown ? "PRIVATE" : "PUBLIC");
                        s.setUpdatedAt(now);
                        fursuitMapper.updateById(s);
                    }
                }
            }
            default -> {
            }
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " is required");
        }
        return value;
    }

    private void assertTargetOwnedByUploader(CopyrightTakedown row, Long userId) {
        if (userId == null || row.getTargetId() == null || row.getTargetType() == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to file a counter-notice for this content");
        }
        Long ownerId;
        switch (row.getTargetType().toUpperCase(Locale.ROOT)) {
            case "ARTWORK" -> {
                if (artworkMapper == null) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Unable to verify artwork ownership");
                }
                Artwork artwork = artworkMapper.selectById(row.getTargetId());
                if (artwork == null || artwork.getDeletedAt() != null) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
                }
                ownerId = artwork.getAuthorUserId();
            }
            case "FURSONA" -> {
                if (fursonaMapper == null) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Unable to verify fursona ownership");
                }
                Fursona fursona = fursonaMapper.selectById(row.getTargetId());
                if (fursona == null || fursona.getDeletedAt() != null) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
                }
                ownerId = fursona.getOwnerUserId();
            }
            case "FURSUIT" -> {
                if (fursuitMapper == null) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Unable to verify fursuit ownership");
                }
                Fursuit fursuit = fursuitMapper.selectById(row.getTargetId());
                if (fursuit == null || fursuit.getDeletedAt() != null) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
                }
                ownerId = fursuit.getOwnerUserId();
            }
            case "COMMENT" -> {
                if (commentMapper == null) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Unable to verify comment ownership");
                }
                Comment comment = commentMapper.selectById(row.getTargetId());
                if (comment == null || comment.getDeletedAt() != null) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "Comment not found");
                }
                ownerId = comment.getAuthorUserId();
            }
            default -> throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported targetType");
        }
        if (!Objects.equals(ownerId, userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the content owner can file a counter-notice");
        }
    }
}
