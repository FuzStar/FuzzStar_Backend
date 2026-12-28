package com.fuzstar.backend.forum.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.forum.model.ForumBoard;
import com.fuzstar.backend.forum.model.ForumBoardSubscription;
import com.fuzstar.backend.forum.model.ForumBookmark;
import com.fuzstar.backend.forum.model.ForumDraft;
import com.fuzstar.backend.forum.model.ForumPostRevision;
import com.fuzstar.backend.forum.model.ForumTopic;
import com.fuzstar.backend.forum.model.ForumTopicReadState;
import com.fuzstar.backend.forum.model.ForumTopicSubscription;
import com.fuzstar.backend.forum.model.ForumUserTrustLevel;
import com.fuzstar.backend.forum.service.ForumBoardService;
import com.fuzstar.backend.forum.service.ForumEngagementService;
import com.fuzstar.backend.forum.service.ForumPostService;
import com.fuzstar.backend.forum.service.ForumTopicService;
import com.fuzstar.backend.forum.service.ForumTrustLevelService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/forum")
@Tag(name = "Forum (Boards, Topics, Posts, Trust & Wiki)")
public class ForumController {

    private final ForumBoardService boardService;
    private final ForumTopicService topicService;
    private final ForumPostService postService;
    private final ForumEngagementService engagementService;
    private final ForumTrustLevelService trustLevelService;

    public ForumController(ForumBoardService boardService,
                           ForumTopicService topicService,
                           ForumPostService postService,
                           ForumEngagementService engagementService,
                           ForumTrustLevelService trustLevelService) {
        this.boardService = boardService;
        this.topicService = topicService;
        this.postService = postService;
        this.engagementService = engagementService;
        this.trustLevelService = trustLevelService;
    }

    @GetMapping("/boards")
    @Operation(summary = "List active forum boards")
    public ApiResponse<List<ForumBoard>> listBoards() {
        return ApiResponse.ok(boardService.listBoards());
    }

    @GetMapping("/boards/{slug}")
    @Operation(summary = "Get forum board detail by slug")
    public ApiResponse<ForumBoard> getBoard(@PathVariable String slug) {
        return ApiResponse.ok(boardService.getBoardBySlug(slug));
    }

    @PutMapping("/boards/{boardId}/subscription")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Subscribe to a forum board (WATCHING/TRACKING/NORMAL/MUTED)")
    public ApiResponse<ForumBoardSubscription> subscribeBoard(@PathVariable Long boardId,
                                                              @RequestParam String level,
                                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(boardService.setBoardSubscription(boardId, principal.userId(), level));
    }

    @GetMapping("/topics")
    @Operation(summary = "List forum topics with BUMP/LATEST/HOT/ESSENCE/MOST_REPLIED sorting")
    public ApiResponse<List<Map<String, Object>>> listTopics(
            @RequestParam(required = false) Long boardId,
            @RequestParam(defaultValue = "BUMP") String sort,
            @RequestParam(required = false) String prefix,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "30") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return ApiResponse.ok(topicService.listTopics(boardId, sort, prefix, tag, keyword, limit, offset));
    }

    @GetMapping("/hot")
    @Operation(summary = "List hot forum topics in the configured sliding window")
    public ApiResponse<List<Map<String, Object>>> listHot(@RequestParam(defaultValue = "30") int limit) {
        return ApiResponse.ok(topicService.listTopics(null, "HOT", null, null, null, limit, 0));
    }

    @GetMapping("/essence")
    @Operation(summary = "List essence (featured) forum topics")
    public ApiResponse<List<Map<String, Object>>> listEssence(@RequestParam(defaultValue = "30") int limit) {
        return ApiResponse.ok(topicService.listTopics(null, "ESSENCE", null, null, null, limit, 0));
    }

    @PostMapping("/topics")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a forum topic (supports embedded furry cards, anonymous, wiki, and poll)")
    public ApiResponse<Map<String, Object>> createTopic(@Valid @RequestBody CreateTopicRequest req,
                                                        @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.createTopic(
                req.boardId(), principal.userId(), req.title(), req.prefix(), req.contentMd(),
                req.contentFormat(), req.tags(), req.embeddedRefs(), Boolean.TRUE.equals(req.anonymous()),
                Boolean.TRUE.equals(req.isWiki()), req.pollQuestion(), req.pollOptions(),
                Boolean.TRUE.equals(req.pollMultiple()), req.pollClosesAt()));
    }

    @GetMapping("/topics/{topicId}")
    @Operation(summary = "Get forum topic detail")
    public ApiResponse<Map<String, Object>> getTopic(@PathVariable Long topicId,
                                                     @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.getTopicDetail(topicId,
                principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @GetMapping("/topics/{topicId}/posts")
    @Operation(summary = "List floor posts for a topic (supports onlyAuthor and fromPostNumber)")
    public ApiResponse<List<Map<String, Object>>> listPosts(
            @PathVariable Long topicId,
            @RequestParam(defaultValue = "false") boolean onlyAuthor,
            @RequestParam(defaultValue = "1") int fromPostNumber,
            @RequestParam(defaultValue = "30") int limit,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(postService.listPosts(topicId, onlyAuthor, fromPostNumber, limit,
                principal == null ? null : principal.userId(),
                principal == null ? null : principal.role()));
    }

    @PostMapping("/topics/{topicId}/posts")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Reply to a forum topic (enforces lock, slow-mode, mute, and TL link check)")
    public ApiResponse<Map<String, Object>> createPost(@PathVariable Long topicId,
                                                       @Valid @RequestBody CreatePostRequest req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(postService.createPost(topicId, principal.userId(), principal.role(),
                req.contentMd(), req.contentFormat(), req.replyToPostNumber(), Boolean.TRUE.equals(req.anonymous())));
    }

    @PutMapping("/posts/{postId}")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Edit a forum post or wiki post (records revision history)")
    public ApiResponse<Map<String, Object>> editPost(@PathVariable Long postId,
                                                     @Valid @RequestBody EditPostRequest req,
                                                     @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(postService.editPost(postId, principal.userId(), principal.role(),
                req.contentMd(), req.contentFormat(), req.editReason()));
    }

    @GetMapping("/posts/{postId}/revisions")
    @Operation(summary = "List edit history revisions for a forum post")
    public ApiResponse<List<ForumPostRevision>> listRevisions(@PathVariable Long postId) {
        return ApiResponse.ok(postService.listRevisions(postId));
    }

    @DeleteMapping("/posts/{postId}")
    @Operation(summary = "Soft delete a forum post (placeholder kept to preserve floor numbering)")
    public ApiResponse<Void> deletePost(@PathVariable Long postId,
                                        @AuthenticationPrincipal AuthPrincipal principal) {
        postService.deletePost(postId, principal.userId(), principal.role());
        return ApiResponse.ok(null);
    }

    @PostMapping("/posts/{postId}/like")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Like a forum post")
    public ApiResponse<Void> likePost(@PathVariable Long postId,
                                      @AuthenticationPrincipal AuthPrincipal principal) {
        postService.likePost(postId, principal.userId());
        return ApiResponse.ok(null);
    }

    @DeleteMapping("/posts/{postId}/like")
    @Operation(summary = "Unlike a forum post")
    public ApiResponse<Void> unlikePost(@PathVariable Long postId,
                                        @AuthenticationPrincipal AuthPrincipal principal) {
        postService.unlikePost(postId, principal.userId());
        return ApiResponse.ok(null);
    }

    @PostMapping("/posts/{postId}/reactions")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Add an emoji reaction to a forum post")
    public ApiResponse<Void> addReaction(@PathVariable Long postId,
                                         @RequestParam String code,
                                         @AuthenticationPrincipal AuthPrincipal principal) {
        postService.addReaction(postId, principal.userId(), code);
        return ApiResponse.ok(null);
    }

    @DeleteMapping("/posts/{postId}/reactions")
    @Operation(summary = "Remove an emoji reaction from a forum post")
    public ApiResponse<Void> removeReaction(@PathVariable Long postId,
                                            @RequestParam String code,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        postService.removeReaction(postId, principal.userId(), code);
        return ApiResponse.ok(null);
    }

    @PutMapping("/topics/{topicId}/read-state")
    @Operation(summary = "Update user's last read floor number for a topic")
    public ApiResponse<ForumTopicReadState> updateReadState(@PathVariable Long topicId,
                                                            @RequestParam int lastReadPostNumber,
                                                            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(engagementService.updateReadState(topicId, principal.userId(), lastReadPostNumber));
    }

    @PutMapping("/topics/{topicId}/subscription")
    @Operation(summary = "Set topic subscription level (WATCHING/TRACKING/NORMAL/MUTED)")
    public ApiResponse<ForumTopicSubscription> setTopicSubscription(@PathVariable Long topicId,
                                                                    @RequestParam String level,
                                                                    @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(engagementService.setTopicSubscription(topicId, principal.userId(), level));
    }

    @PostMapping("/bookmarks")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Bookmark a forum topic or floor post with optional reminder")
    public ApiResponse<ForumBookmark> createBookmark(@Valid @RequestBody BookmarkRequest req,
                                                     @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(engagementService.createBookmark(
                principal.userId(), req.topicId(), req.postId(), req.note(), req.remindAt()));
    }

    @GetMapping("/bookmarks")
    @Operation(summary = "List my forum bookmarks")
    public ApiResponse<List<ForumBookmark>> listBookmarks(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(engagementService.listBookmarks(principal.userId()));
    }

    @DeleteMapping("/bookmarks/{bookmarkId}")
    @Operation(summary = "Delete a forum bookmark")
    public ApiResponse<Void> deleteBookmark(@PathVariable Long bookmarkId,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        engagementService.deleteBookmark(bookmarkId, principal.userId());
        return ApiResponse.ok(null);
    }

    @PutMapping("/drafts")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Auto-save a forum topic/reply draft")
    public ApiResponse<ForumDraft> saveDraft(@Valid @RequestBody DraftRequest req,
                                             @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(engagementService.saveDraft(principal.userId(), req.draftKey(),
                req.boardId(), req.topicId(), req.title(), req.prefix(), req.contentFormat(), req.contentMd()));
    }

    @GetMapping("/drafts")
    @Operation(summary = "List my saved forum drafts")
    public ApiResponse<List<ForumDraft>> listDrafts(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(engagementService.listDrafts(principal.userId()));
    }

    @DeleteMapping("/drafts/{draftKey}")
    @Operation(summary = "Delete a saved forum draft")
    public ApiResponse<Void> deleteDraft(@PathVariable String draftKey,
                                         @AuthenticationPrincipal AuthPrincipal principal) {
        engagementService.deleteDraft(principal.userId(), draftKey);
        return ApiResponse.ok(null);
    }

    @GetMapping("/polls/{pollId}")
    @Operation(summary = "Get forum poll results")
    public ApiResponse<Map<String, Object>> getPoll(@PathVariable Long pollId) {
        return ApiResponse.ok(engagementService.getPollResults(pollId));
    }

    @PostMapping("/polls/{pollId}/vote")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Vote on a forum topic poll")
    public ApiResponse<Map<String, Object>> votePoll(@PathVariable Long pollId,
                                                     @Valid @RequestBody PollVoteRequest req,
                                                     @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(engagementService.votePoll(pollId, principal.userId(), req.optionIndices()));
    }

    @GetMapping("/me/trust-level")
    @Operation(summary = "Get current user's forum trust level (TL0-TL4) and metrics")
    public ApiResponse<Map<String, Object>> myTrustLevel(@AuthenticationPrincipal AuthPrincipal principal) {
        int level = trustLevelService.getOrComputeTrustLevel(principal.userId());
        ForumUserTrustLevel row = trustLevelService.getOrCreate(principal.userId());
        return ApiResponse.ok(Map.of("trustLevel", level, "metrics", row));
    }

    // Topic moderation actions (board moderators, moderators, or admins)
    @PostMapping("/topics/{topicId}/solved")
    @Operation(summary = "Mark a floor post as the accepted best answer")
    public ApiResponse<ForumTopic> markSolved(@PathVariable Long topicId,
                                              @RequestParam Long postId,
                                              @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.markSolved(topicId, postId, principal.userId(), principal.role()));
    }

    @PatchMapping("/topics/{topicId}/pin")
    @Operation(summary = "Pin or unpin a topic (NONE/BOARD/GLOBAL)")
    public ApiResponse<ForumTopic> pin(@PathVariable Long topicId,
                                       @RequestParam String pinScope,
                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.pinTopic(topicId, pinScope, principal.userId(), principal.role()));
    }

    @PatchMapping("/topics/{topicId}/essence")
    @Operation(summary = "Toggle essence (featured) flag on a topic")
    public ApiResponse<ForumTopic> essence(@PathVariable Long topicId,
                                           @RequestParam boolean value,
                                           @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.setEssence(topicId, value, principal.userId(), principal.role()));
    }

    @PatchMapping("/topics/{topicId}/lock")
    @Operation(summary = "Lock or unlock a topic")
    public ApiResponse<ForumTopic> lock(@PathVariable Long topicId,
                                        @RequestParam boolean value,
                                        @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.setLocked(topicId, value, principal.userId(), principal.role()));
    }

    @PatchMapping("/topics/{topicId}/sink")
    @Operation(summary = "Sink or unsink a topic (stops bumping on new replies)")
    public ApiResponse<ForumTopic> sink(@PathVariable Long topicId,
                                        @RequestParam boolean value,
                                        @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.setSunk(topicId, value, principal.userId(), principal.role()));
    }

    @PatchMapping("/topics/{topicId}/slow-mode")
    @Operation(summary = "Configure per-topic reply slow mode interval in seconds")
    public ApiResponse<ForumTopic> slowMode(@PathVariable Long topicId,
                                            @RequestParam @Min(0) @Max(86400) int seconds,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.setSlowMode(topicId, seconds, principal.userId(), principal.role()));
    }

    @PatchMapping("/topics/{topicId}/wiki")
    @Operation(summary = "Toggle collaborative wiki mode on a topic OP post")
    public ApiResponse<ForumTopic> wiki(@PathVariable Long topicId,
                                        @RequestParam boolean value,
                                        @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.setWiki(topicId, value, principal.userId(), principal.role()));
    }

    @PostMapping("/topics/{topicId}/move")
    @Operation(summary = "Move a topic to another board")
    public ApiResponse<ForumTopic> move(@PathVariable Long topicId,
                                        @RequestParam Long targetBoardId,
                                        @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.moveTopic(topicId, targetBoardId, principal.userId(), principal.role()));
    }

    @PostMapping("/topics/{topicId}/merge")
    @Operation(summary = "Merge a topic's posts into a target topic")
    public ApiResponse<Map<String, Object>> merge(@PathVariable Long topicId,
                                                  @RequestParam Long targetTopicId,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.mergeTopics(topicId, targetTopicId, principal.userId(), principal.role()));
    }

    @PostMapping("/topics/{topicId}/split")
    @Operation(summary = "Split selected posts into a new topic")
    public ApiResponse<Map<String, Object>> split(@PathVariable Long topicId,
                                                  @Valid @RequestBody SplitTopicRequest req,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(topicService.splitTopic(topicId, req.postIds(),
                req.targetBoardId(), req.newTitle(), principal.userId(), principal.role()));
    }

    @GetMapping(value = "/rss", produces = MediaType.APPLICATION_XML_VALUE)
    @Operation(summary = "Global forum RSS 2.0 feed")
    public String globalRss() {
        return topicService.buildRssXml(null);
    }

    @GetMapping(value = "/boards/{slug}/rss", produces = MediaType.APPLICATION_XML_VALUE)
    @Operation(summary = "Per-board forum RSS 2.0 feed")
    public String boardRss(@PathVariable String slug) {
        return topicService.buildRssXml(slug);
    }

    public record CreateTopicRequest(
            @NotNull Long boardId,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 32) String prefix,
            @NotBlank @Size(max = 20000) String contentMd,
            @Size(max = 16) String contentFormat,
            @Size(max = 8) List<@Size(max = 32) String> tags,
            @Size(max = 6) List<Map<String, Object>> embeddedRefs,
            Boolean anonymous,
            Boolean isWiki,
            @Size(max = 200) String pollQuestion,
            @Size(max = 10) List<@Size(max = 100) String> pollOptions,
            Boolean pollMultiple,
            OffsetDateTime pollClosesAt
    ) {}

    public record CreatePostRequest(
            @NotBlank @Size(max = 20000) String contentMd,
            @Size(max = 16) String contentFormat,
            Integer replyToPostNumber,
            Boolean anonymous
    ) {}

    public record EditPostRequest(
            @NotBlank @Size(max = 20000) String contentMd,
            @Size(max = 16) String contentFormat,
            @Size(max = 200) String editReason
    ) {}

    public record BookmarkRequest(
            @NotNull Long topicId,
            Long postId,
            @Size(max = 300) String note,
            OffsetDateTime remindAt
    ) {}

    public record DraftRequest(
            @Size(max = 64) String draftKey,
            Long boardId,
            Long topicId,
            @Size(max = 200) String title,
            @Size(max = 32) String prefix,
            @Size(max = 16) String contentFormat,
            @Size(max = 20000) String contentMd
    ) {}

    public record PollVoteRequest(@NotEmpty @Size(max = 10) List<Integer> optionIndices) {}

    public record SplitTopicRequest(
            @NotEmpty @Size(max = 100) List<Long> postIds,
            @NotNull Long targetBoardId,
            @NotBlank @Size(max = 200) String newTitle
    ) {}
}
