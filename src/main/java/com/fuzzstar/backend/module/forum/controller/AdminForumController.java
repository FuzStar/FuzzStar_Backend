package com.fuzzstar.backend.module.forum.controller;

import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.ModerationProperties;
import com.fuzzstar.backend.module.forum.service.ForumService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 论坛管理端接口。管理员名单来自 fuzstar.moderation.admin-user-ids 配置。
 */
@RestController
@RequestMapping("/api/admin/forum")
public class AdminForumController {

    private final ForumService forumService;
    private final ModerationProperties props;

    public AdminForumController(ForumService forumService, ModerationProperties props) {
        this.forumService = forumService;
        this.props = props;
    }

    public record UpdateSectionReq(String name, String description, Integer sortOrder, Integer status) {
    }

    @GetMapping("/sections")
    public ApiResult<List<ForumService.SectionView>> sections(@AuthenticationPrincipal Jwt jwt) {
        requireAdmin(jwt);
        // 管理端返回全部版区，含停用的
        return ApiResult.ok(forumService.listSections(true));
    }

    @PostMapping("/sections")
    public ApiResult<ForumService.SectionView> createSection(@AuthenticationPrincipal Jwt jwt,
                                                             @RequestBody ForumService.CreateSectionCmd cmd) {
        requireAdmin(jwt);
        return ApiResult.ok(forumService.createSection(currentUserId(jwt), cmd));
    }

    @PutMapping("/sections/{id}")
    public ApiResult<ForumService.SectionView> updateSection(@AuthenticationPrincipal Jwt jwt,
                                                             @PathVariable long id,
                                                             @RequestBody UpdateSectionReq req) {
        requireAdmin(jwt);
        return ApiResult.ok(forumService.updateSection(currentUserId(jwt), id,
                new ForumService.UpdateSectionCmd(req.name(), req.description(),
                        req.sortOrder(), req.status())));
    }

    @PutMapping("/topics/{id}/pin")
    public ApiResult<Void> pin(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                               @RequestBody ForumService.SetFlagCmd cmd) {
        requireAdmin(jwt);
        if (cmd.value() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少置顶取值");
        }
        forumService.setPinned(currentUserId(jwt), id, cmd.value());
        return ApiResult.ok();
    }

    @PutMapping("/topics/{id}/lock")
    public ApiResult<Void> lock(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                @RequestBody ForumService.SetFlagCmd cmd) {
        requireAdmin(jwt);
        if (cmd.value() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少锁定取值");
        }
        forumService.setLocked(currentUserId(jwt), id, cmd.value());
        return ApiResult.ok();
    }

    private void requireAdmin(Jwt jwt) {
        if (!props.isAdmin(currentUserId(jwt))) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
    }

    private long currentUserId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "令牌主体无效");
        }
    }
}
