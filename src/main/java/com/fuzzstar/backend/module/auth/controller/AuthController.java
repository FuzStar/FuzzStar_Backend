package com.fuzzstar.backend.module.auth.controller;

import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.FuzzstarProperties;
import com.fuzzstar.backend.common.ratelimit.MemoryRateLimiter;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.service.TokenService;
import com.fuzzstar.backend.module.auth.service.UserService;
import com.fuzzstar.backend.module.auth.service.VerifyCodeService;
import com.fuzzstar.backend.module.auth.service.VerifyCodeService.Scene;
import com.fuzzstar.backend.module.report.service.ModerationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 注册、登录与令牌维护接口，均为无状态 JSON 请求。
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final UserService userService;
    private final VerifyCodeService verifyCodeService;
    private final TokenService tokenService;
    private final MemoryRateLimiter rateLimiter;
    private final PasswordEncoder passwordEncoder;
    private final FuzzstarProperties props;
    private final ModerationService moderationService;

    public AuthController(UserService userService, VerifyCodeService verifyCodeService,
                          TokenService tokenService, MemoryRateLimiter rateLimiter,
                          PasswordEncoder passwordEncoder, FuzzstarProperties props,
                          ModerationService moderationService) {
        this.userService = userService;
        this.verifyCodeService = verifyCodeService;
        this.tokenService = tokenService;
        this.rateLimiter = rateLimiter;
        this.passwordEncoder = passwordEncoder;
        this.props = props;
        this.moderationService = moderationService;
    }

    public record SendSmsCodeReq(
            @NotBlank @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确") String phone,
            @NotBlank String scene) {
    }

    public record SendEmailCodeReq(
            @NotBlank @Email String email,
            @NotBlank String scene) {
    }

    public record RegisterReq(
            @NotBlank String username,
            @NotBlank @Size(min = 8, max = 64) String password,
            String phone,
            String smsCode,
            String email,
            String emailCode,
            String nickname) {
    }

    public record PasswordLoginReq(@NotBlank String account, @NotBlank String password) {
    }

    public record SmsLoginReq(
            @NotBlank String phone,
            @NotBlank String code) {
    }

    public record RefreshReq(@NotBlank String refreshToken) {
    }

    @PostMapping("/code/sms")
    public ApiResult<Void> sendSmsCode(@Valid @RequestBody SendSmsCodeReq req) {
        verifyCodeService.sendSmsCode(req.phone(), req.scene());
        return ApiResult.ok();
    }

    @PostMapping("/code/email")
    public ApiResult<Void> sendEmailCode(@Valid @RequestBody SendEmailCodeReq req) {
        verifyCodeService.sendEmailCode(req.email(), req.scene());
        return ApiResult.ok();
    }

    @PostMapping("/register")
    public ApiResult<TokenService.AuthTokens> register(@Valid @RequestBody RegisterReq req) {
        boolean hasPhone = StringUtils.hasText(req.phone());
        boolean hasEmail = StringUtils.hasText(req.email());
        if (!hasPhone && !hasEmail) {
            throw new BizException(ErrorCode.PARAM_INVALID, "至少绑定手机号或邮箱其一");
        }
        if (hasPhone && !StringUtils.hasText(req.smsCode())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请输入短信验证码");
        }
        if (hasEmail && !StringUtils.hasText(req.emailCode())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "请输入邮箱验证码");
        }
        if (hasPhone) {
            verifyCodeService.verify(req.phone(), Scene.REGISTER, req.smsCode());
        }
        if (hasEmail) {
            verifyCodeService.verify(req.email(), Scene.REGISTER, req.emailCode());
        }

        UserEntity user = userService.register(req.username(), req.password(),
                hasPhone ? req.phone() : null, hasEmail ? req.email() : null, req.nickname());
        return ApiResult.ok(tokenService.issueTokens(user));
    }

    @PostMapping("/login")
    public ApiResult<TokenService.AuthTokens> login(@Valid @RequestBody PasswordLoginReq req) {
        String failKey = "login:fail:" + req.account();
        FuzzstarProperties.Security conf = requireConf();
        if (!rateLimiter.tryAcquire(failKey, conf.lockDuration(), conf.loginMaxFailures())) {
            throw new BizException(ErrorCode.ACCOUNT_LOCKED);
        }

        UserEntity user = userService.getByAccount(req.account());
        boolean matched = user != null && StringUtils.hasText(user.getPasswordHash())
                && passwordEncoder.matches(req.password(), user.getPasswordHash());
        if (!matched) {
            throw new BizException(ErrorCode.LOGIN_FAILED);
        }
        userService.requireActive(user);

        rateLimiter.reset(failKey);
        return ApiResult.ok(tokenService.issueTokens(user));
    }

    @PostMapping("/login/sms")
    public ApiResult<TokenService.AuthTokens> loginBySms(@Valid @RequestBody SmsLoginReq req) {
        verifyCodeService.verify(req.phone(), Scene.LOGIN, req.code());
        UserEntity user = userService.getByPhone(req.phone());
        if (user == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "该手机号尚未注册");
        }
        userService.requireActive(user);
        return ApiResult.ok(tokenService.issueTokens(user));
    }

    @PostMapping("/token/refresh")
    public ApiResult<TokenService.AuthTokens> refresh(@Valid @RequestBody RefreshReq req) {
        return ApiResult.ok(tokenService.refresh(req.refreshToken()));
    }

    @PostMapping("/logout")
    public ApiResult<Void> logout(@Valid @RequestBody RefreshReq req) {
        tokenService.revoke(req.refreshToken());
        return ApiResult.ok();
    }

    public record AppealReq(
            @NotBlank String account,
            @NotBlank String password,
            @NotBlank @Size(max = 1000, message = "申诉说明过长") String description) {
    }

    /** 被封禁用户无法登录，凭账号密码验证身份后提交申诉 */
    @PostMapping("/appeal")
    public ApiResult<Void> appeal(@Valid @RequestBody AppealReq req) {
        String failKey = "appeal:fail:" + req.account();
        FuzzstarProperties.Security conf = requireConf();
        if (!rateLimiter.tryAcquire(failKey, conf.lockDuration(), conf.loginMaxFailures())) {
            throw new BizException(ErrorCode.ACCOUNT_LOCKED);
        }
        UserEntity user = userService.getByAccount(req.account());
        boolean matched = user != null && StringUtils.hasText(user.getPasswordHash())
                && passwordEncoder.matches(req.password(), user.getPasswordHash());
        if (!matched) {
            throw new BizException(ErrorCode.LOGIN_FAILED);
        }
        moderationService.submitAppeal(user.getId(), req.description());
        rateLimiter.reset(failKey);
        return ApiResult.ok();
    }

    private FuzzstarProperties.Security requireConf() {
        FuzzstarProperties.Security conf = props.security();
        if (conf == null || conf.loginMaxFailures() == null || conf.lockDuration() == null) {
            throw new IllegalStateException("fuzstar.security 登录限制配置缺失");
        }
        return conf;
    }
}
