package com.fuzstar.backend.dm.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.CursorPage;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.dm.model.DmViews;
import com.fuzstar.backend.dm.service.DirectMessageService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/dm")
@Tag(name = "Direct Messages (Restricted Icebreaker 1v1)")
public class DmController {

    private final DirectMessageService service;

    public DmController(DirectMessageService service) {
        this.service = service;
    }

    @PostMapping("/leads")
    @RequireFeature(configKey = "feature.dm.enabled", penaltyFeature = "DM", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.dm_per_minute")
    @Operation(summary = "Send a single plain-text icebreaker (optionally carrying a whitelisted internal card) to a non-mutual user")
    public ApiResponse<DmViews.ConversationView> sendLead(@Valid @RequestBody SendLeadRequest req,
                                                          @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.sendLead(principal.userId(), req.targetUserId(), req.body(),
                req.cardType(), req.cardRefId()));
    }

    @GetMapping("/conversations")
    @RequireFeature(configKey = "feature.dm.enabled")
    @Operation(summary = "List own conversations (cursor paginated)")
    public ApiResponse<CursorPage<DmViews.ConversationView>> listConversations(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return ApiResponse.ok(service.listConversations(principal.userId(), cursor, limit));
    }

    @GetMapping("/conversations/{conversationId}/messages")
    @RequireFeature(configKey = "feature.dm.enabled")
    @Operation(summary = "List messages in a conversation (cursor paginated, participant only)")
    public ApiResponse<CursorPage<DmViews.MessageView>> listMessages(
            @PathVariable Long conversationId,
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(service.listMessages(principal.userId(), conversationId, cursor, limit));
    }

    @PostMapping("/conversations/{conversationId}/messages")
    @RequireFeature(configKey = "feature.dm.enabled", penaltyFeature = "DM", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.dm_per_minute")
    @Operation(summary = "Send a message; the recipient's first reply unlocks a PENDING conversation")
    public ApiResponse<DmViews.MessageView> sendMessage(
            @PathVariable Long conversationId,
            @Valid @RequestBody SendMessageRequest req,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.sendMessage(principal.userId(), conversationId, req.body(),
                req.cardType(), req.cardRefId()));
    }

    @PostMapping("/conversations/{conversationId}/read")
    @RequireFeature(configKey = "feature.dm.enabled")
    @RateLimit(configKey = "ratelimit.dm_per_minute")
    @Operation(summary = "Mark a conversation as read")
    public ApiResponse<Void> markRead(@PathVariable Long conversationId,
                                      @AuthenticationPrincipal AuthPrincipal principal) {
        service.markRead(principal.userId(), conversationId);
        return ApiResponse.ok();
    }

    @DeleteMapping("/conversations/{conversationId}/messages/{messageId}")
    @RequireFeature(configKey = "feature.dm.enabled")
    @RateLimit(configKey = "ratelimit.dm_per_minute")
    @Operation(summary = "Recall own message within window, or delete the other party's message from own view")
    public ApiResponse<Void> deleteMessage(@PathVariable Long conversationId,
                                           @PathVariable Long messageId,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        service.deleteMessage(principal.userId(), conversationId, messageId);
        return ApiResponse.ok();
    }

    @PostMapping("/conversations/{conversationId}/hide")
    @RequireFeature(configKey = "feature.dm.enabled")
    @RateLimit(configKey = "ratelimit.dm_per_minute")
    @Operation(summary = "Hide a conversation from own list without removing the permanent dedup record")
    public ApiResponse<Void> hideConversation(@PathVariable Long conversationId,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        service.hideConversation(principal.userId(), conversationId);
        return ApiResponse.ok();
    }

    @PostMapping("/messages/{messageId}/reports")
    @RequireFeature(configKey = "feature.dm.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Report a DM message into the moderation queue")
    public ApiResponse<Void> reportMessage(@PathVariable Long messageId,
                                           @Valid @RequestBody ReportMessageRequest req,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        service.reportMessage(principal.userId(), messageId, req.reason(), req.description());
        return ApiResponse.ok();
    }

    public record SendLeadRequest(@NotNull Long targetUserId,
                                  @NotBlank @Size(max = 4000) String body,
                                  @Size(max = 48) String cardType,
                                  Long cardRefId) {
        public SendLeadRequest(Long targetUserId, String body) {
            this(targetUserId, body, null, null);
        }
    }

    public record SendMessageRequest(@NotBlank @Size(max = 4000) String body,
                                     @Size(max = 48) String cardType,
                                     Long cardRefId) {
        public SendMessageRequest(String body) {
            this(body, null, null);
        }
    }

    public record ReportMessageRequest(@NotBlank @Size(max = 64) String reason,
                                       @Size(max = 2000) String description) {
    }
}
