package com.fuzstar.backend.social.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.audit.service.AuditService;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.PublicContentCache;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.mapper.CommentMapper;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import com.fuzstar.backend.social.model.Comment;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/social")
@Tag(name = "Social (Light Public Interactions - No DM)")
public class SocialController {

    private final UserFollowMapper followMapper;
    private final CommentMapper commentMapper;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;
    private final DynamicConfigService configService;
    private final ArtworkMapper artworkMapper;
    private final UserMapper userMapper;
    private final PublicContentCache publicCache;
    private final AuditService auditService;

    public SocialController(UserFollowMapper followMapper,
                            CommentMapper commentMapper,
                            AbacPolicyEngine abac,
                            SensitiveWordSafetyAdapter safety,
                            DynamicConfigService configService,
                            ArtworkMapper artworkMapper,
                            UserMapper userMapper,
                            PublicContentCache publicCache,
                            AuditService auditService) {
        this.followMapper = followMapper;
        this.commentMapper = commentMapper;
        this.abac = abac;
        this.safety = safety;
        this.configService = configService;
        this.artworkMapper = artworkMapper;
        this.userMapper = userMapper;
        this.publicCache = publicCache;
        this.auditService = auditService;
    }

    @PostMapping("/follows/{targetUserId}")
    @RequireFeature(configKey = "feature.social.enabled", penaltyFeature = "FOLLOW")
    public ApiResponse<Void> follow(@PathVariable Long targetUserId, @AuthenticationPrincipal AuthPrincipal principal) {
        if (principal.userId().equals(targetUserId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Cannot follow yourself");
        }
        if (userMapper.selectById(targetUserId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        abac.assertNotBlocked(principal.userId(), targetUserId);
        followMapper.follow(principal.userId(), targetUserId);
        auditService.record(principal.userId(), "USER_FOLLOWED", "USER", String.valueOf(targetUserId), Map.of());
        return ApiResponse.ok();
    }

    @DeleteMapping("/follows/{targetUserId}")
    public ApiResponse<Void> unfollow(@PathVariable Long targetUserId, @AuthenticationPrincipal AuthPrincipal principal) {
        followMapper.unfollow(principal.userId(), targetUserId);
        auditService.record(principal.userId(), "USER_UNFOLLOWED", "USER", String.valueOf(targetUserId), Map.of());
        return ApiResponse.ok();
    }

    @PostMapping("/artworks/{artworkId}/comments")
    @RequireFeature(configKey = "feature.comment.enabled", penaltyFeature = "COMMENT", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Post a comment on an artwork")
    public ApiResponse<Comment> addComment(@PathVariable Long artworkId,
                                           @Valid @RequestBody CreateCommentRequest req,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        String clean = safety.sanitizePlainText(req.content());
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(clean);
        if (check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
        Artwork artwork = artworkMapper.selectById(artworkId);
        if (artwork == null || artwork.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!"PUBLIC".equals(artwork.getVisibility()) && !principal.userId().equals(artwork.getAuthorUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Artwork is not public");
        }
        if (req.parentCommentId() != null) {
            Comment parent = commentMapper.selectById(req.parentCommentId());
            if (parent == null || parent.getDeletedAt() != null || !artworkId.equals(parent.getArtworkId())) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Parent comment does not belong to this artwork");
            }
        }
        String modMode = configService.getString("moderation.mode");
        String status = (check.decision() == ContentSafetyGateway.Decision.REVIEW || "REVIEW_THEN_POST".equals(modMode))
                ? "PENDING" : "APPROVED";

        Comment c = new Comment();
        c.setArtworkId(artworkId);
        c.setAuthorUserId(principal.userId());
        c.setParentCommentId(req.parentCommentId());
        c.setContent(clean);
        c.setModerationStatus(status);
        c.setCreatedAt(OffsetDateTime.now());
        commentMapper.insert(c);
        publicCache.evict("comments:" + artworkId);
        auditService.record(principal.userId(), "COMMENT_CREATED", "COMMENT", String.valueOf(c.getId()),
                Map.of("artworkId", String.valueOf(artworkId)));
        return ApiResponse.ok(c);
    }

    @GetMapping("/artworks/{artworkId}/comments")
    public ApiResponse<List<Comment>> listComments(@PathVariable Long artworkId) {
        return ApiResponse.ok(publicCache.get("comments:" + artworkId, () -> commentMapper.selectList(new LambdaQueryWrapper<Comment>()
                .eq(Comment::getArtworkId, artworkId)
                .eq(Comment::getModerationStatus, "APPROVED")
                .isNull(Comment::getDeletedAt)
                .orderByAsc(Comment::getCreatedAt))));
    }

    public record CreateCommentRequest(@NotBlank @Size(max = 1000) String content, Long parentCommentId) {}
}
