package com.fuzzstar.backend.module.report.controller;

import com.fuzzstar.backend.common.access.AccessControl;
import com.fuzzstar.backend.common.access.Permissions;
import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.ModerationProperties;
import com.fuzzstar.backend.module.report.service.ModerationService;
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
 * 管理端接口。举报处理要求 moderation:report:handle，
 * 申诉处理要求 moderation:appeal:handle，权限点互不包含。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminModerationController {

    private final ModerationService moderationService;
    private final ModerationProperties props;
    private final AccessControl accessControl;

    public AdminModerationController(ModerationService moderationService, ModerationProperties props,
                                     AccessControl accessControl) {
        this.moderationService = moderationService;
        this.props = props;
        this.accessControl = accessControl;
    }

    public record HandleReq(Integer result, String note) {
    }

    @GetMapping("/reports")
    public ApiResult<List<ModerationService.ReportView>> reports(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "0") long cursor) {
        accessControl.require(currentUserId(jwt), Permissions.MODERATION_REPORT_HANDLE);
        return ApiResult.ok(moderationService.listReports(status, cursor, props.pageSize()));
    }

    @PostMapping("/reports/{id}/handle")
    public ApiResult<Void> handleReport(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                        @RequestBody HandleReq req) {
        if (req.result() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少处理结果");
        }
        accessControl.require(currentUserId(jwt), Permissions.MODERATION_REPORT_HANDLE);
        moderationService.handleReport(currentUserId(jwt), id, req.result(), req.note());
        return ApiResult.ok();
    }

    @GetMapping("/appeals")
    public ApiResult<List<ModerationService.AppealView>> appeals(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "0") long cursor) {
        accessControl.require(currentUserId(jwt), Permissions.MODERATION_APPEAL_HANDLE);
        return ApiResult.ok(moderationService.listAppeals(status, cursor, props.pageSize()));
    }

    @PostMapping("/appeals/{id}/handle")
    public ApiResult<Void> handleAppeal(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
                                        @RequestBody HandleReq req) {
        if (req.result() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少处理结果");
        }
        accessControl.require(currentUserId(jwt), Permissions.MODERATION_APPEAL_HANDLE);
        moderationService.handleAppeal(currentUserId(jwt), id, req.result(), req.note());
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
