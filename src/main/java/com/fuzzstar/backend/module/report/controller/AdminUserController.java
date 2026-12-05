package com.fuzzstar.backend.module.report.controller;

import com.fuzzstar.backend.common.access.AccessControl;
import com.fuzzstar.backend.common.access.Permissions;
import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.service.UserService;
import com.fuzzstar.backend.module.report.service.MuteService;
import com.fuzzstar.backend.module.report.service.UserModerationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户风控管理端点：封禁/解封要求 moderation:user:ban，
 * 禁言/解除禁言要求 moderation:user:mute（版区授权可禁言本版区）。
 */
@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final UserModerationService userModerationService;
    private final MuteService muteService;
    private final UserService userService;
    private final AccessControl accessControl;

    public AdminUserController(UserModerationService userModerationService,
                               MuteService muteService, UserService userService,
                               AccessControl accessControl) {
        this.userModerationService = userModerationService;
        this.muteService = muteService;
        this.userService = userService;
        this.accessControl = accessControl;
    }

    public record BanReq(String reason) {
    }

    public record UserView(long id, String username, String nickname, int status,
                           List<MuteService.MuteView> activeMutes) {
    }

    /** 管理台用户列表：keyset 分页，账号状态与禁言权限任一命中即可查看 */
    @GetMapping
    public ApiResult<List<UserService.UserRow>> list(@AuthenticationPrincipal Jwt jwt,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(required = false) Integer status,
                                                      @RequestParam(defaultValue = "0") long cursor,
                                                      @RequestParam(defaultValue = "20") int limit) {
        requireBanPermission(jwt);
        return ApiResult.ok(userService.listUsers(keyword, status, cursor, Math.min(Math.max(limit, 1), 50)));
    }

    /** 用户风控状态：账号状态 + 当前生效中的禁言 */
    @GetMapping("/{id}")
    public ApiResult<UserView> detail(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        requireBanPermission(jwt);
        UserEntity user = userService.getById(id);
        if (user == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "用户不存在");
        }
        return ApiResult.ok(new UserView(user.getId(), user.getUsername(), user.getNickname(),
                user.getStatus() == null ? 0 : user.getStatus(), muteService.activeMutes(id)));
    }

    /** 直接封禁：状态置 1 + 吊销全部刷新令牌 + 访问令牌实时失效 + 系统通知 */
    @PostMapping("/{id}/ban")
    public ApiResult<Void> ban(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                               @RequestBody(required = false) BanReq req) {
        userModerationService.ban(currentUserId(jwt), id, req == null ? null : req.reason());
        return ApiResult.ok();
    }

    @PostMapping("/{id}/unban")
    public ApiResult<Void> unban(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        userModerationService.unban(currentUserId(jwt), id);
        return ApiResult.ok();
    }

    /** 禁言：scopeType 0=全站 / 1=版区（scopeId 必填），hours 1-720，到期自动解除 */
    @PostMapping("/{id}/mute")
    public ApiResult<MuteService.MuteView> mute(@AuthenticationPrincipal Jwt jwt,
                                                @PathVariable long id,
                                                @RequestBody MuteService.MuteCmd cmd) {
        return ApiResult.ok(muteService.mute(currentUserId(jwt), id, cmd));
    }

    @PostMapping("/{id}/unmute")
    public ApiResult<Void> unmute(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                  @RequestBody(required = false) MuteService.UnmuteCmd cmd) {
        muteService.unmute(currentUserId(jwt), id,
                cmd == null ? new MuteService.UnmuteCmd(null, null) : cmd);
        return ApiResult.ok();
    }

    private void requireBanPermission(Jwt jwt) {
        // 详情页用于封禁与禁言两类操作的前置查询，任一权限点可读
        long operator = currentUserId(jwt);
        if (!accessControl.has(operator, Permissions.MODERATION_USER_BAN)
                && !accessControl.has(operator, Permissions.MODERATION_USER_MUTE)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
    }

    private long currentUserId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
