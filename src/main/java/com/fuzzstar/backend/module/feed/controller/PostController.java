package com.fuzzstar.backend.module.feed.controller;

import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.MediaProperties;
import com.fuzzstar.backend.module.feed.service.PostService;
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
public class PostController {

    private final PostService postService;
    private final MediaProperties mediaProps;

    public PostController(PostService postService, MediaProperties mediaProps) {
        this.postService = postService;
        this.mediaProps = mediaProps;
    }

    public record CreateReq(String content, Integer visibility, List<Long> mediaIds) {
    }

    /** cursor=0 从最新开始；响应末条 id 即下一页 cursor，空列表表示到底了 */
    @GetMapping("/feed")
    public ApiResult<List<PostService.FeedItem>> feed(@AuthenticationPrincipal Jwt jwt,
                                                      @RequestParam(defaultValue = "0") long cursor) {
        return ApiResult.ok(postService.feed(cursor, mediaProps.feedSize()));
    }

    @PostMapping("/posts")
    public ApiResult<PostService.FeedItem> create(@AuthenticationPrincipal Jwt jwt,
                                                  @RequestBody CreateReq req) {
        return ApiResult.ok(postService.create(currentUserId(jwt),
                new PostService.CreateCmd(req.content(), req.visibility(), req.mediaIds())));
    }

    @GetMapping("/posts/{id}")
    public ApiResult<PostService.FeedItem> view(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        return ApiResult.ok(postService.view(currentUserId(jwt), id));
    }

    @DeleteMapping("/posts/{id}")
    public ApiResult<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        postService.delete(currentUserId(jwt), id);
        return ApiResult.ok();
    }

    /** 用户主页的动态列表；看自己时包含仅自己可见的 */
    @GetMapping("/users/{userId}/posts")
    public ApiResult<List<PostService.FeedItem>> byUser(@AuthenticationPrincipal Jwt jwt,
                                                        @PathVariable long userId,
                                                        @RequestParam(defaultValue = "0") long cursor) {
        return ApiResult.ok(postService.byUser(currentUserId(jwt), userId,
                cursor, mediaProps.feedSize()));
    }

    private long currentUserId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "令牌主体无效");
        }
    }
}
