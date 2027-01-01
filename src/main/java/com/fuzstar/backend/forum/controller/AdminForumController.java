package com.fuzstar.backend.forum.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.forum.model.ForumBoard;
import com.fuzstar.backend.forum.model.ForumUserTrustLevel;
import com.fuzstar.backend.forum.service.ForumBoardService;
import com.fuzstar.backend.forum.service.ForumTopicService;
import com.fuzstar.backend.forum.service.ForumTrustLevelService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/forum")
@Tag(name = "Admin - Forum Boards, Moderators & Trust Levels")
public class AdminForumController {

    private final ForumBoardService boardService;
    private final ForumTrustLevelService trustLevelService;
    private final ForumTopicService topicService;

    public AdminForumController(ForumBoardService boardService,
                                ForumTrustLevelService trustLevelService,
                                ForumTopicService topicService) {
        this.boardService = boardService;
        this.trustLevelService = trustLevelService;
        this.topicService = topicService;
    }

    @PostMapping("/boards")
    @PreAuthorize("@rbac.hasPerm('forum:admin')")
    @Operation(summary = "Create a forum board")
    public ApiResponse<ForumBoard> createBoard(@Valid @RequestBody CreateBoardRequest req,
                                               @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(boardService.createBoard(
                req.slug(), req.name(), req.description(), req.iconKey(), req.parentId(),
                req.sortOrder() == null ? 0 : req.sortOrder(), req.prefixes(),
                req.minTrustLevel() == null ? 0 : req.minTrustLevel(),
                Boolean.TRUE.equals(req.allowAnonymous()),
                req.allowPolls() == null || req.allowPolls(),
                req.allowWiki() == null || req.allowWiki(),
                req.allowSolved() == null || req.allowSolved(),
                req.defaultSlowModeSeconds() == null ? 0 : req.defaultSlowModeSeconds(),
                principal.userId()));
    }

    @PutMapping("/boards/{boardId}")
    @PreAuthorize("@rbac.hasPerm('forum:admin')")
    @Operation(summary = "Update forum board rules and settings")
    public ApiResponse<ForumBoard> updateBoard(@PathVariable Long boardId,
                                               @Valid @RequestBody UpdateBoardRequest req,
                                               @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(boardService.updateBoard(boardId, req.name(), req.description(),
                req.prefixes(), req.minTrustLevel(), req.allowAnonymous(), req.allowPolls(),
                req.allowWiki(), req.allowSolved(), req.defaultSlowModeSeconds(),
                req.isArchived(), principal.userId()));
    }

    @PostMapping("/boards/{boardId}/moderators/{userId}")
    @PreAuthorize("@rbac.hasPerm('forum:admin')")
    @Operation(summary = "Grant board moderator permission to a user")
    public ApiResponse<Void> grantModerator(@PathVariable Long boardId,
                                            @PathVariable Long userId,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        boardService.grantModerator(boardId, userId, principal.userId());
        return ApiResponse.ok(null);
    }

    @DeleteMapping("/boards/{boardId}/moderators/{userId}")
    @PreAuthorize("@rbac.hasPerm('forum:admin')")
    @Operation(summary = "Revoke board moderator permission from a user")
    public ApiResponse<Void> revokeModerator(@PathVariable Long boardId,
                                             @PathVariable Long userId,
                                             @AuthenticationPrincipal AuthPrincipal principal) {
        boardService.revokeModerator(boardId, userId, principal.userId());
        return ApiResponse.ok(null);
    }

    @PutMapping("/users/{userId}/trust-level")
    @PreAuthorize("@rbac.hasPerm('forum:admin')")
    @Operation(summary = "Manually override and optionally lock a user's forum trust level (TL0-TL4)")
    public ApiResponse<ForumUserTrustLevel> setTrustLevel(@PathVariable Long userId,
                                                          @RequestParam @Min(0) @Max(4) int level,
                                                          @RequestParam(defaultValue = "true") boolean locked,
                                                          @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(trustLevelService.adminSetTrustLevel(userId, level, locked, principal.userId()));
    }

    @GetMapping("/anonymous/reveal")
    @PreAuthorize("@rbac.hasPerm('forum:admin')")
    @Operation(summary = "Reveal real author of an anonymous forum topic or post (audited)")
    public ApiResponse<Map<String, Object>> revealAnonymous(@RequestParam String targetType,
                                                            @RequestParam Long targetId,
                                                            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.revealAnonymousAuthor(targetType, targetId, principal.userId()));
    }

    public record CreateBoardRequest(
            @NotBlank @Size(max = 64) String slug,
            @NotBlank @Size(max = 100) String name,
            @Size(max = 500) String description,
            @Size(max = 64) String iconKey,
            Long parentId,
            Integer sortOrder,
            @Size(max = 20) List<@Size(max = 32) String> prefixes,
            Integer minTrustLevel,
            Boolean allowAnonymous,
            Boolean allowPolls,
            Boolean allowWiki,
            Boolean allowSolved,
            Integer defaultSlowModeSeconds
    ) {}

    public record UpdateBoardRequest(
            @Size(max = 100) String name,
            @Size(max = 500) String description,
            @Size(max = 20) List<@Size(max = 32) String> prefixes,
            Integer minTrustLevel,
            Boolean allowAnonymous,
            Boolean allowPolls,
            Boolean allowWiki,
            Boolean allowSolved,
            Integer defaultSlowModeSeconds,
            Boolean isArchived
    ) {}
}
