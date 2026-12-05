package com.fuzzstar.backend.module.auth.controller;

import com.fuzzstar.backend.common.access.AccessControl;
import com.fuzzstar.backend.common.access.Permissions;
import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.module.auth.service.ClientService;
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
 * 开放平台客户端管理。所有端点要求 client:manage 权限（仅全局作用域）；
 * ADMIN_USER_IDS 白名单作为超管兜底通路。
 * client_secret 明文只在创建与重置响应中出现一次，落库均为 {bcrypt} 哈希。
 */
@RestController
@RequestMapping("/api/admin/clients")
public class AdminClientController {

    private final ClientService clientService;
    private final AccessControl accessControl;

    public AdminClientController(ClientService clientService, AccessControl accessControl) {
        this.clientService = clientService;
        this.accessControl = accessControl;
    }

    @GetMapping
    public ApiResult<List<ClientService.ClientView>> list(@AuthenticationPrincipal Jwt jwt) {
        accessControl.require(currentUserId(jwt), Permissions.CLIENT_MANAGE);
        return ApiResult.ok(clientService.list());
    }

    @GetMapping("/{clientId}")
    public ApiResult<ClientService.ClientView> detail(@AuthenticationPrincipal Jwt jwt,
                                                      @PathVariable String clientId) {
        accessControl.require(currentUserId(jwt), Permissions.CLIENT_MANAGE);
        return ApiResult.ok(clientService.get(clientId));
    }

    @PostMapping
    public ApiResult<ClientService.CreatedClient> create(@AuthenticationPrincipal Jwt jwt,
                                                         @RequestBody ClientService.CreateCmd cmd) {
        accessControl.require(currentUserId(jwt), Permissions.CLIENT_MANAGE);
        return ApiResult.ok(clientService.create(cmd));
    }

    @PostMapping("/{clientId}/update")
    public ApiResult<ClientService.ClientView> update(@AuthenticationPrincipal Jwt jwt,
                                                      @PathVariable String clientId,
                                                      @RequestBody ClientService.UpdateCmd cmd) {
        accessControl.require(currentUserId(jwt), Permissions.CLIENT_MANAGE);
        return ApiResult.ok(clientService.update(clientId, cmd));
    }

    @PostMapping("/{clientId}/reset-secret")
    public ApiResult<ClientService.CreatedClient> resetSecret(@AuthenticationPrincipal Jwt jwt,
                                                              @PathVariable String clientId) {
        accessControl.require(currentUserId(jwt), Permissions.CLIENT_MANAGE);
        return ApiResult.ok(clientService.resetSecret(clientId));
    }

    @PostMapping("/{clientId}/delete")
    public ApiResult<Void> delete(@AuthenticationPrincipal Jwt jwt,
                                  @PathVariable String clientId) {
        accessControl.require(currentUserId(jwt), Permissions.CLIENT_MANAGE);
        clientService.delete(clientId);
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
