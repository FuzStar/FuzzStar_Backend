package com.fuzzstar.backend.module.auth.controller;

import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.service.UserService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MeController {

    private final UserService userService;

    public MeController(UserService userService) {
        this.userService = userService;
    }

    public record MeResp(long id, String username, String nickname,
                         String email, String phone, String createdAt) {
    }

    @GetMapping("/api/me")
    public ApiResult<MeResp> me(@AuthenticationPrincipal Jwt jwt) {
        long userId;
        try {
            userId = Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "令牌主体无效");
        }
        UserEntity user = userService.getById(userId);
        userService.requireActive(user);
        return ApiResult.ok(new MeResp(user.getId(), user.getUsername(), user.getNickname(),
                user.getEmail(), user.getPhone(), user.getCreatedAt() == null ? null
                : user.getCreatedAt().toString()));
    }
}
