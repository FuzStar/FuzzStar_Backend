package com.fuzstar.backend.forum.enhanced.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.forum.enhanced.model.ForumPostDraft;
import com.fuzstar.backend.forum.enhanced.model.ForumPostEditRevision;
import com.fuzstar.backend.forum.enhanced.model.ForumThreadSubscription;
import com.fuzstar.backend.forum.enhanced.service.ForumEnhancedService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/forum/v2")
@Tag(name = "Forum Enhancements (Drafts, Edit Locks, Revisions, Subscriptions)")
public class ForumEnhancedController {

    private final ForumEnhancedService service;

    public ForumEnhancedController(ForumEnhancedService service) {
        this.service = service;
    }

    @PostMapping("/drafts")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create or autosave a forum post draft")
    public ApiResponse<ForumPostDraft> saveDraft(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @Valid @RequestBody SaveDraftRequest req) {
        return ApiResponse.ok(service.saveDraft(principal.userId(), req.draftId(), req.threadId(),
                req.boardId(), req.title(), req.contentHtml(), req.contentText()));
    }

    @GetMapping("/drafts")
    @Operation(summary = "List my autosaved forum drafts")
    public ApiResponse<List<ForumPostDraft>> listMyDrafts(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.listMyDrafts(principal.userId()));
    }

    @DeleteMapping("/drafts/{draftId}")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Delete one of my forum drafts")
    public ApiResponse<Void> deleteDraft(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long draftId) {
        service.deleteDraft(principal.userId(), draftId);
        return ApiResponse.ok();
    }

    @PostMapping("/posts/{postId}/edit-lock")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Acquire or renew an edit conflict lock on a forum post")
    public ApiResponse<Map<String, Object>> acquireEditLock(@AuthenticationPrincipal AuthPrincipal principal,
                                                            @PathVariable Long postId) {
        return ApiResponse.ok(service.acquireEditLock(postId, principal.userId()));
    }

    @DeleteMapping("/posts/{postId}/edit-lock")
    @Operation(summary = "Release an edit conflict lock on a forum post")
    public ApiResponse<Void> releaseEditLock(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long postId) {
        service.releaseEditLock(postId, principal.userId(), "ADMIN".equalsIgnoreCase(principal.role()));
        return ApiResponse.ok();
    }

    @GetMapping("/posts/{postId}/revisions")
    @Operation(summary = "List revision history for a forum post")
    public ApiResponse<List<ForumPostEditRevision>> listRevisions(@PathVariable Long postId) {
        return ApiResponse.ok(service.listRevisions(postId));
    }

    @PostMapping("/threads/{threadId}/subscription")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Subscribe to a forum thread")
    public ApiResponse<ForumThreadSubscription> subscribe(@AuthenticationPrincipal AuthPrincipal principal,
                                                          @PathVariable Long threadId,
                                                          @Valid @RequestBody SubscribeRequest req) {
        return ApiResponse.ok(service.subscribeThread(principal.userId(), threadId, req.notifyMode()));
    }

    @DeleteMapping("/threads/{threadId}/subscription")
    @Operation(summary = "Unsubscribe from a forum thread")
    public ApiResponse<Void> unsubscribe(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long threadId) {
        service.unsubscribeThread(principal.userId(), threadId);
        return ApiResponse.ok();
    }

    @GetMapping("/subscriptions")
    @Operation(summary = "List my forum thread subscriptions")
    public ApiResponse<List<ForumThreadSubscription>> mySubscriptions(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.listMySubscriptions(principal.userId()));
    }

    public record SaveDraftRequest(
            Long draftId,
            Long threadId,
            Long boardId,
            @Size(max = 200) String title,
            @Size(max = 100000) String contentHtml,
            @Size(max = 100000) String contentText
    ) {}

    public record SubscribeRequest(@Size(max = 24) String notifyMode) {}
}
