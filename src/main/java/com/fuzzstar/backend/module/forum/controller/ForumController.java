package com.fuzzstar.backend.module.forum.controller;

import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.ForumProperties;
import com.fuzzstar.backend.module.forum.service.ForumService;
import com.fuzzstar.backend.module.interact.service.ReactionService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 论坛用户端接口。主题与回复正文均为 Markdown 原文，由前端渲染。
 */
@RestController
@RequestMapping("/api/forum")
public class ForumController {

    private final ForumService forumService;
    private final ForumProperties props;

    public ForumController(ForumService forumService, ForumProperties props) {
        this.forumService = forumService;
        this.props = props;
    }

    public record UpdateTopicReq(String title, String contentMd, List<String> tags, String reason) {
    }

    public record CreateReplyReq(String contentMd, Long replyToId) {
    }

    public record UpdateReplyReq(String contentMd, String reason) {
    }

    @GetMapping("/sections")
    public ApiResult<List<ForumService.SectionView>> sections() {
        return ApiResult.ok(forumService.listSections(false));
    }

    /** cursor=0 从最新开始，pinned 仅首页返回；响应 nextCursor 为 0 表示到底了 */
    @GetMapping("/sections/{id}/topics")
    public ApiResult<ForumService.SectionTopicsPage> topics(@AuthenticationPrincipal Jwt jwt,
                                                            @PathVariable long id,
                                                            @RequestParam(defaultValue = "0") long cursor) {
        return ApiResult.ok(forumService.listTopics(currentUserId(jwt), id, cursor));
    }

    /**
     * 版区热门主题：cursor 为 "score:id" 双键（如 "7:123"），0 表示从头开始。
     * score = 窗口内点赞*3 + 回复*2，窗口与权重走 fuzstar.hot 配置。
     */
    @GetMapping("/sections/{id}/topics/hot")
    public ApiResult<ForumService.SectionTopicsPage> hotTopics(@AuthenticationPrincipal Jwt jwt,
                                                               @PathVariable long id,
                                                               @RequestParam(defaultValue = "0") String cursor) {
        long[] keys = parseScoreCursor(cursor);
        return ApiResult.ok(forumService.listTopicsHot(currentUserId(jwt), id, keys[0], keys[1]));
    }

    @PostMapping("/topics")
    public ApiResult<ForumService.TopicDetail> createTopic(@AuthenticationPrincipal Jwt jwt,
                                                           @RequestBody ForumService.CreateTopicCmd cmd) {
        return ApiResult.ok(forumService.createTopic(currentUserId(jwt), cmd));
    }

    @GetMapping("/topics/{id}")
    public ApiResult<ForumService.TopicDetail> topic(@AuthenticationPrincipal Jwt jwt,
                                                     @PathVariable long id) {
        return ApiResult.ok(forumService.viewTopic(currentUserId(jwt), id));
    }

    @PutMapping("/topics/{id}")
    public ApiResult<ForumService.TopicDetail> updateTopic(@AuthenticationPrincipal Jwt jwt,
                                                           @PathVariable long id,
                                                           @RequestBody UpdateTopicReq req) {
        return ApiResult.ok(forumService.updateTopic(currentUserId(jwt), id,
                new ForumService.UpdateTopicCmd(req.title(), req.contentMd(), req.tags(), req.reason())));
    }

    @DeleteMapping("/topics/{id}")
    public ApiResult<Void> deleteTopic(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        forumService.deleteTopic(currentUserId(jwt), id);
        return ApiResult.ok();
    }

    @GetMapping("/topics/{id}/replies")
    public ApiResult<List<ForumService.ReplyView>> replies(@AuthenticationPrincipal Jwt jwt,
                                                           @PathVariable long id,
                                                           @RequestParam(defaultValue = "0") long cursor) {
        return ApiResult.ok(forumService.listReplies(currentUserId(jwt), id, cursor));
    }

    @PostMapping("/topics/{id}/replies")
    public ApiResult<ForumService.ReplyView> reply(@AuthenticationPrincipal Jwt jwt,
                                                   @PathVariable long id,
                                                   @RequestBody CreateReplyReq req) {
        return ApiResult.ok(forumService.addReply(currentUserId(jwt), id,
                new ForumService.CreateReplyCmd(req.contentMd(), req.replyToId())));
    }

    @PutMapping("/replies/{id}")
    public ApiResult<ForumService.ReplyView> updateReply(@AuthenticationPrincipal Jwt jwt,
                                                         @PathVariable long id,
                                                         @RequestBody UpdateReplyReq req) {
        return ApiResult.ok(forumService.updateReply(currentUserId(jwt), id,
                new ForumService.UpdateReplyCmd(req.contentMd(), req.reason())));
    }

    @DeleteMapping("/replies/{id}")
    public ApiResult<Void> deleteReply(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        forumService.deleteReply(currentUserId(jwt), id);
        return ApiResult.ok();
    }

    @GetMapping("/topics/{id}/revisions")
    public ApiResult<List<ForumService.RevisionView>> topicRevisions(@PathVariable long id) {
        return ApiResult.ok(forumService.listTopicRevisions(id));
    }

    @GetMapping("/replies/{id}/revisions")
    public ApiResult<List<ForumService.RevisionView>> replyRevisions(@PathVariable long id) {
        return ApiResult.ok(forumService.listReplyRevisions(id));
    }

    @PostMapping("/topics/{id}/like")
    public ApiResult<ForumService.LikeResp> likeTopic(@AuthenticationPrincipal Jwt jwt,
                                                      @PathVariable long id) {
        return ApiResult.ok(forumService.toggleTopicLike(currentUserId(jwt), id));
    }

    @PostMapping("/replies/{id}/like")
    public ApiResult<ForumService.LikeResp> likeReply(@AuthenticationPrincipal Jwt jwt,
                                                      @PathVariable long id) {
        return ApiResult.ok(forumService.toggleReplyLike(currentUserId(jwt), id));
    }

    @PostMapping("/topics/{id}/bookmark")
    public ApiResult<ForumService.BookmarkResp> bookmark(@AuthenticationPrincipal Jwt jwt,
                                                         @PathVariable long id) {
        return ApiResult.ok(forumService.toggleBookmark(currentUserId(jwt), id));
    }

    public record ReactionReq(String emoji) {
    }

    @PostMapping("/topics/{id}/reactions")
    public ApiResult<ReactionService.ReactionState> topicReaction(@AuthenticationPrincipal Jwt jwt,
                                                                  @PathVariable long id,
                                                                  @RequestBody ReactionReq req) {
        return ApiResult.ok(forumService.toggleTopicReaction(currentUserId(jwt), id, req.emoji()));
    }

    @PostMapping("/replies/{id}/reactions")
    public ApiResult<ReactionService.ReactionState> replyReaction(@AuthenticationPrincipal Jwt jwt,
                                                                  @PathVariable long id,
                                                                  @RequestBody ReactionReq req) {
        return ApiResult.ok(forumService.toggleReplyReaction(currentUserId(jwt), id, req.emoji()));
    }

    @PutMapping("/topics/{id}/solutions/{replyId}")
    public ApiResult<Void> acceptSolution(@AuthenticationPrincipal Jwt jwt,
                                          @PathVariable long id, @PathVariable long replyId) {
        forumService.acceptSolution(currentUserId(jwt), id, replyId);
        return ApiResult.ok();
    }

    @DeleteMapping("/topics/{id}/solution")
    public ApiResult<Void> unacceptSolution(@AuthenticationPrincipal Jwt jwt,
                                            @PathVariable long id) {
        forumService.unacceptSolution(currentUserId(jwt), id);
        return ApiResult.ok();
    }

    private long[] parseScoreCursor(String cursor) {
        if (cursor == null || cursor.isBlank() || cursor.equals("0")) {
            return new long[]{0, 0};
        }
        String[] parts = cursor.split(":");
        if (parts.length != 2) {
            throw new BizException(ErrorCode.PARAM_INVALID, "cursor 格式为 score:id");
        }
        try {
            return new long[]{Long.parseLong(parts[0]), Long.parseLong(parts[1])};
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "cursor 格式为 score:id");
        }
    }

    @GetMapping("/bookmarks")
    public ApiResult<List<ForumService.TopicSummary>> bookmarks(@AuthenticationPrincipal Jwt jwt,
                                                                @RequestParam(defaultValue = "0") long cursor) {
        return ApiResult.ok(forumService.listBookmarks(currentUserId(jwt), cursor));
    }

    private long currentUserId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "令牌主体无效");
        }
    }
}
