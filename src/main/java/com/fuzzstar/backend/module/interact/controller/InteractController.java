package com.fuzzstar.backend.module.interact.controller;

import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.InteractProperties;
import com.fuzzstar.backend.module.interact.service.InteractService;
import com.fuzzstar.backend.module.interact.service.ReactionService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class InteractController {

    private final InteractService interactService;
    private final InteractProperties props;
    private final ReactionService reactionService;

    public InteractController(InteractService interactService, InteractProperties props,
                              ReactionService reactionService) {
        this.interactService = interactService;
        this.props = props;
        this.reactionService = reactionService;
    }

    public record CreateCommentReq(Long postId, Long parentId, String content) {
    }

    public record ReactionReq(String emoji) {
    }

    @PostMapping("/posts/{id}/like")
    public ApiResult<InteractService.LikeResp> likePost(@AuthenticationPrincipal Jwt jwt,
                                                        @PathVariable long id) {
        return ApiResult.ok(interactService.togglePostLike(currentUserId(jwt), id));
    }

    @PostMapping("/comments/{id}/like")
    public ApiResult<InteractService.LikeResp> likeComment(@AuthenticationPrincipal Jwt jwt,
                                                           @PathVariable long id) {
        return ApiResult.ok(interactService.toggleCommentLike(currentUserId(jwt), id));
    }

    @PostMapping("/comments")
    public ApiResult<InteractService.CommentView> addComment(@AuthenticationPrincipal Jwt jwt,
                                                             @RequestBody CreateCommentReq req) {
        if (req.postId() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少动态 id");
        }
        return ApiResult.ok(interactService.addComment(currentUserId(jwt),
                new InteractService.CreateCommentCmd(req.postId(), req.parentId(), req.content())));
    }

    /** cursor=0 从最早的评论开始；响应末条 id 即下一页 cursor */
    @GetMapping("/posts/{id}/comments")
    public ApiResult<List<InteractService.CommentView>> listComments(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable long id,
            @RequestParam(defaultValue = "0") long cursor) {
        return ApiResult.ok(interactService.listComments(currentUserId(jwt), id,
                cursor, props.commentPage()));
    }

    @DeleteMapping("/comments/{id}")
    public ApiResult<Void> deleteComment(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        interactService.deleteComment(currentUserId(jwt), id);
        return ApiResult.ok();
    }

    @PostMapping("/posts/{id}/reactions")
    public ApiResult<ReactionService.ReactionState> postReaction(@AuthenticationPrincipal Jwt jwt,
                                                                 @PathVariable long id,
                                                                 @RequestBody ReactionReq req) {
        return ApiResult.ok(reactionService.toggle(currentUserId(jwt),
                ReactionService.TARGET_POST, id, req.emoji()));
    }

    @PostMapping("/comments/{id}/reactions")
    public ApiResult<ReactionService.ReactionState> commentReaction(@AuthenticationPrincipal Jwt jwt,
                                                                    @PathVariable long id,
                                                                    @RequestBody ReactionReq req) {
        return ApiResult.ok(reactionService.toggle(currentUserId(jwt),
                ReactionService.TARGET_COMMENT, id, req.emoji()));
    }

    @PostMapping("/users/{id}/follow")
    public ApiResult<InteractService.FollowResp> follow(@AuthenticationPrincipal Jwt jwt,
                                                        @PathVariable long id) {
        return ApiResult.ok(interactService.toggleFollow(currentUserId(jwt), id));
    }

    @GetMapping("/users/{id}/follow-stats")
    public ApiResult<InteractService.FollowStats> followStats(@AuthenticationPrincipal Jwt jwt,
                                                              @PathVariable long id) {
        return ApiResult.ok(interactService.followStats(id));
    }

    private long currentUserId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "令牌主体无效");
        }
    }
}
