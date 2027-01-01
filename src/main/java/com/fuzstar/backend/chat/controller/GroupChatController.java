package com.fuzstar.backend.chat.controller;

import com.fuzstar.backend.chat.model.ChatMessage;
import com.fuzstar.backend.chat.model.ChatRoom;
import com.fuzstar.backend.chat.model.ChatRoomMember;
import com.fuzstar.backend.chat.service.ChatRealtimeHub;
import com.fuzstar.backend.chat.service.GroupChatService;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/chat")
@Tag(name = "Open Group Chat (SSE + WebSocket Dual Transport)")
public class GroupChatController {

    private final GroupChatService service;
    private final ChatRealtimeHub realtimeHub;

    public GroupChatController(GroupChatService service, ChatRealtimeHub realtimeHub) {
        this.service = service;
        this.realtimeHub = realtimeHub;
    }

    @GetMapping("/capabilities")
    @Operation(summary = "Get configured group chat transport mode and policy")
    public ApiResponse<Map<String, Object>> capabilities() {
        return ApiResponse.ok(service.capabilities());
    }

    @GetMapping("/rooms")
    @Operation(summary = "List active public group chat rooms")
    public ApiResponse<List<ChatRoom>> listRooms(@RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(service.listActiveRooms(limit));
    }

    @PostMapping("/rooms")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a group chat room")
    public ApiResponse<ChatRoom> createRoom(@AuthenticationPrincipal AuthPrincipal principal,
                                            @Valid @RequestBody CreateRoomRequest req) {
        return ApiResponse.ok(service.createRoom(principal.userId(), req.roomKey(), req.roomType(),
                req.title(), req.description(), req.minAgePolicy(), req.slowModeSeconds(), req.maxMembers()));
    }

    @PostMapping("/rooms/{roomId}/join")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Join a group chat room")
    public ApiResponse<ChatRoomMember> join(@AuthenticationPrincipal AuthPrincipal principal,
                                            @PathVariable Long roomId) {
        return ApiResponse.ok(service.joinRoom(principal.userId(), roomId));
    }

    @PostMapping("/rooms/{roomId}/invite")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Invite a member into a private or managed group chat room")
    public ApiResponse<ChatRoomMember> invite(@AuthenticationPrincipal AuthPrincipal principal,
                                              @PathVariable Long roomId,
                                              @Valid @RequestBody InviteMemberRequest req) {
        return ApiResponse.ok(service.inviteMember(principal.userId(), roomId, req.userId(),
                "ADMIN".equalsIgnoreCase(principal.role())));
    }

    @PostMapping("/rooms/{roomId}/leave")
    @Operation(summary = "Leave a group chat room")
    public ApiResponse<Void> leave(@AuthenticationPrincipal AuthPrincipal principal,
                                   @PathVariable Long roomId) {
        service.leaveRoom(principal.userId(), roomId);
        return ApiResponse.ok();
    }

    @PostMapping("/rooms/{roomId}/ws-ticket")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Issue a single-use 30s WebSocket handshake ticket for this room")
    public ApiResponse<Map<String, Object>> issueWsTicket(@AuthenticationPrincipal AuthPrincipal principal,
                                                          @PathVariable Long roomId) {
        return ApiResponse.ok(service.issueWsTicket(principal.userId(), roomId));
    }

    @GetMapping("/rooms/{roomId}/messages")
    @Operation(summary = "List recent messages in a group chat room")
    public ApiResponse<List<ChatMessage>> listMessages(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long roomId,
                                                       @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(service.listMessages(principal.userId(), roomId, limit));
    }

    @GetMapping("/rooms/{roomId}/messages/sync")
    @Operation(summary = "Incremental delta sync: fetch messages strictly after afterId in ascending order")
    public ApiResponse<List<ChatMessage>> syncMessages(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long roomId,
                                                       @RequestParam(defaultValue = "0") long afterId,
                                                       @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(service.listMessagesAfter(principal.userId(), roomId, afterId, limit));
    }

    @PostMapping("/rooms/{roomId}/messages")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Send a message to a group chat room (supports idempotent clientMsgId)")
    public ApiResponse<ChatMessage> sendMessage(@AuthenticationPrincipal AuthPrincipal principal,
                                                @PathVariable Long roomId,
                                                @Valid @RequestBody SendMessageRequest req) {
        return ApiResponse.ok(service.sendMessage(principal.userId(), roomId,
                req.content(), req.replyToMsgId(), req.msgType(), req.clientMsgId()));
    }

    @DeleteMapping("/rooms/{roomId}/messages/{messageId}")
    @Operation(summary = "Recall a message in a group chat room")
    public ApiResponse<ChatMessage> recall(@AuthenticationPrincipal AuthPrincipal principal,
                                           @PathVariable Long roomId,
                                           @PathVariable Long messageId) {
        return ApiResponse.ok(service.recallMessage(principal.userId(), roomId, messageId,
                "ADMIN".equalsIgnoreCase(principal.role())));
    }

    @PostMapping("/rooms/{roomId}/members/{userId}/mute")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Mute or unmute a member in a group chat room")
    public ApiResponse<ChatRoomMember> mute(@AuthenticationPrincipal AuthPrincipal principal,
                                            @PathVariable Long roomId,
                                            @PathVariable Long userId,
                                            @Valid @RequestBody MuteRequest req) {
        return ApiResponse.ok(service.muteMember(principal.userId(), roomId, userId,
                req.minutes() == null ? 0 : req.minutes(), "ADMIN".equalsIgnoreCase(principal.role())));
    }

    @GetMapping(value = "/rooms/{roomId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Subscribe to SSE real-time stream for a group chat room")
    public SseEmitter stream(@AuthenticationPrincipal AuthPrincipal principal,
                             @PathVariable Long roomId) {
        return realtimeHub.subscribeSse(roomId, principal.userId());
    }

    public record CreateRoomRequest(
            @NotBlank @Size(max = 80) String roomKey,
            @Size(max = 32) String roomType,
            @NotBlank @Size(max = 120) String title,
            @Size(max = 500) String description,
            @Size(max = 32) String minAgePolicy,
            Integer slowModeSeconds,
            Integer maxMembers
    ) {}

    public record InviteMemberRequest(@NotNull Long userId) {}

    public record SendMessageRequest(
            @NotBlank @Size(max = 2000) String content,
            Long replyToMsgId,
            @Size(max = 24) String msgType,
            @Size(max = 64) String clientMsgId
    ) {
        public SendMessageRequest(String content, Long replyToMsgId, String msgType) {
            this(content, replyToMsgId, msgType, null);
        }
    }

    public record MuteRequest(Integer minutes) {}
}
