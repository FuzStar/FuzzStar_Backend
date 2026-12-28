package com.fuzstar.backend.social.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.model.Comment;
import com.fuzstar.backend.social.service.SocialService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/social")
@Tag(name = "Social (Light Public Interactions - Restricted Icebreaker DM)")
public class SocialController {

    private final SocialService socialService;

    public SocialController(SocialService socialService) {
        this.socialService = socialService;
    }

    @PostMapping("/follows/{targetUserId}")
    @RequireFeature(configKey = "feature.social.enabled", penaltyFeature = "FOLLOW")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<Void> follow(@PathVariable Long targetUserId, @AuthenticationPrincipal AuthPrincipal principal) {
        socialService.follow(principal.userId(), targetUserId);
        return ApiResponse.ok();
    }

    @DeleteMapping("/follows/{targetUserId}")
    public ApiResponse<Void> unfollow(@PathVariable Long targetUserId, @AuthenticationPrincipal AuthPrincipal principal) {
        socialService.unfollow(principal.userId(), targetUserId);
        return ApiResponse.ok();
    }

    @PostMapping("/artworks/{artworkId}/like")
    @RequireFeature(configKey = "feature.social.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<Void> like(@PathVariable Long artworkId, @AuthenticationPrincipal AuthPrincipal principal) {
        socialService.like(artworkId, principal.userId(), principal.role());
        return ApiResponse.ok();
    }

    @DeleteMapping("/artworks/{artworkId}/like")
    public ApiResponse<Void> unlike(@PathVariable Long artworkId, @AuthenticationPrincipal AuthPrincipal principal) {
        socialService.unlike(artworkId, principal.userId());
        return ApiResponse.ok();
    }

    @PostMapping("/artworks/{artworkId}/bookmark")
    @RequireFeature(configKey = "feature.social.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    public ApiResponse<Void> bookmark(@PathVariable Long artworkId, @AuthenticationPrincipal AuthPrincipal principal) {
        socialService.bookmark(artworkId, principal.userId(), principal.role());
        return ApiResponse.ok();
    }

    @DeleteMapping("/artworks/{artworkId}/bookmark")
    public ApiResponse<Void> unbookmark(@PathVariable Long artworkId, @AuthenticationPrincipal AuthPrincipal principal) {
        socialService.unbookmark(artworkId, principal.userId());
        return ApiResponse.ok();
    }

    @GetMapping("/bookmarks")
    @Operation(summary = "List current user's bookmarked artworks")
    public ApiResponse<List<Artwork>> listBookmarks(@RequestParam(defaultValue = "50") int limit,
                                                    @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(socialService.listBookmarks(principal.userId(), principal.role(), limit));
    }

    @PostMapping("/artworks/{artworkId}/comments")
    @RequireFeature(configKey = "feature.comment.enabled", penaltyFeature = "COMMENT", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Post a comment on an artwork")
    public ApiResponse<Comment> addComment(@PathVariable Long artworkId,
                                           @Valid @RequestBody CreateCommentRequest req,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(socialService.addComment(
                artworkId, principal.userId(), principal.role(), req.content(), req.parentCommentId()));
    }

    @DeleteMapping("/comments/{commentId}")
    public ApiResponse<Void> deleteComment(@PathVariable Long commentId, @AuthenticationPrincipal AuthPrincipal principal) {
        socialService.deleteComment(commentId, principal.userId(), principal.role());
        return ApiResponse.ok();
    }

    @PostMapping("/comments/{commentId}/like")
    @Operation(summary = "Like a comment (updates like_count for HOT sorting)")
    public ApiResponse<Void> likeComment(@PathVariable Long commentId, @AuthenticationPrincipal AuthPrincipal principal) {
        socialService.likeComment(commentId, principal.userId());
        return ApiResponse.ok();
    }

    @DeleteMapping("/comments/{commentId}/like")
    @Operation(summary = "Unlike a comment")
    public ApiResponse<Void> unlikeComment(@PathVariable Long commentId, @AuthenticationPrincipal AuthPrincipal principal) {
        socialService.unlikeComment(commentId, principal.userId());
        return ApiResponse.ok();
    }

    public ApiResponse<List<Comment>> listComments(Long artworkId, int limit, AuthPrincipal principal) {
        return listComments(artworkId, null, "LATEST", null, limit, principal);
    }

    @GetMapping("/artworks/{artworkId}/comments")
    public ApiResponse<List<Comment>> listComments(@PathVariable Long artworkId,
                                                   @RequestParam(required = false) Long parentId,
                                                   @RequestParam(defaultValue = "LATEST") String sort,
                                                   @RequestParam(required = false) Long cursor,
                                                   @RequestParam(defaultValue = "50") int limit,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(socialService.listComments(
                artworkId, parentId, sort, cursor, limit, principal.userId(), principal.role()));
    }

    public record CreateCommentRequest(@NotBlank @Size(max = 1000) String content, Long parentCommentId) {}
}
