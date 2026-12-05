package com.fuzzstar.backend.module.auth.controller;

import com.fuzzstar.backend.common.access.AccessControl;
import com.fuzzstar.backend.common.access.Permissions;
import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.module.auth.service.RoleService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 角色与授权管理。所有写操作要求 role:assign 权限；
 * ADMIN_USER_IDS 白名单作为超管兜底通路。
 */
@RestController
@RequestMapping("/api/admin/roles")
public class AdminRoleController {

    private final RoleService roleService;
    private final AccessControl accessControl;

    public AdminRoleController(RoleService roleService, AccessControl accessControl) {
        this.roleService = roleService;
        this.accessControl = accessControl;
    }

    public record AssignReq(Long userId, String roleCode, Integer scopeType, Long scopeId) {
    }

    @GetMapping
    public ApiResult<List<RoleService.RoleView>> roles(@AuthenticationPrincipal Jwt jwt) {
        accessControl.require(currentUserId(jwt), Permissions.ROLE_ASSIGN);
        return ApiResult.ok(roleService.listRoles());
    }

    @GetMapping("/users/{userId}")
    public ApiResult<List<RoleService.GrantView>> grants(@AuthenticationPrincipal Jwt jwt,
                                                         @PathVariable long userId) {
        accessControl.require(currentUserId(jwt), Permissions.ROLE_ASSIGN);
        return ApiResult.ok(roleService.grantsOf(userId));
    }

    @PostMapping("/assign")
    public ApiResult<RoleService.GrantView> assign(@AuthenticationPrincipal Jwt jwt,
                                                   @RequestBody AssignReq req) {
        accessControl.require(currentUserId(jwt), Permissions.ROLE_ASSIGN);
        if (req.userId() == null || req.roleCode() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少用户或角色");
        }
        return ApiResult.ok(roleService.assign(currentUserId(jwt),
                new RoleService.Grant(req.userId(), req.roleCode(),
                        req.scopeType(), req.scopeId())));
    }

    @PostMapping("/revoke")
    public ApiResult<Void> revoke(@AuthenticationPrincipal Jwt jwt,
                                  @RequestBody AssignReq req) {
        accessControl.require(currentUserId(jwt), Permissions.ROLE_ASSIGN);
        if (req.userId() == null || req.roleCode() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少用户或角色");
        }
        roleService.revoke(currentUserId(jwt), req.userId(), req.roleCode(),
                req.scopeType(), req.scopeId());
        return ApiResult.ok();
    }

    private long currentUserId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "令牌主体无效");
        }
    }
}
