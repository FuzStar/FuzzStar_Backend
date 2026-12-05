package com.fuzzstar.backend.module.report.controller;

import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.ModerationProperties;
import com.fuzzstar.backend.module.report.service.ModerationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ModerationService moderationService;
    private final ModerationProperties props;

    public ReportController(ModerationService moderationService, ModerationProperties props) {
        this.moderationService = moderationService;
        this.props = props;
    }

    public record ReportReq(Integer targetType, Long targetId, String reason, String description) {
    }

    @PostMapping
    public ApiResult<Void> report(@AuthenticationPrincipal Jwt jwt, @RequestBody ReportReq req) {
        if (req.targetType() == null || req.targetId() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "缺少举报目标");
        }
        moderationService.report(currentUserId(jwt),
                new ModerationService.ReportCmd(req.targetType(), req.targetId(),
                        req.reason(), req.description()));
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
