package com.fuzstar.backend.fursona.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.fursona.mapper.FursuitLogMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.fursona.model.FursuitLog;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/fursuits/{fursuitId}/logs")
@Tag(name = "Fursuit Care & Outing Logs")
public class FursuitLogController {

    private final FursuitMapper fursuitMapper;
    private final FursuitLogMapper logMapper;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;

    public FursuitLogController(FursuitMapper fursuitMapper,
                                FursuitLogMapper logMapper,
                                AbacPolicyEngine abac,
                                SensitiveWordSafetyAdapter safety) {
        this.fursuitMapper = fursuitMapper;
        this.logMapper = logMapper;
        this.abac = abac;
        this.safety = safety;
    }

    @PostMapping
    @RequireFeature(configKey = "feature.fursuit.enabled")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Add a CARE_PRIVATE (owner-only) or OUTING_PUBLIC fursuit log entry")
    public ApiResponse<FursuitLog> addLog(@PathVariable Long fursuitId,
                                          @Valid @RequestBody CreateLogRequest req,
                                          @AuthenticationPrincipal AuthPrincipal principal) {
        Fursuit s = fursuitMapper.selectById(fursuitId);
        if (s == null || s.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        if (!s.getOwnerUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only fursuit owner can add logs");
        }
        String type = "OUTING_PUBLIC".equalsIgnoreCase(req.logType()) ? "OUTING_PUBLIC" : "CARE_PRIVATE";
        String safeTitle = safety.sanitizePlainText(req.title());
        String safeContent = safety.sanitizeMarkdownText(req.content());
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(safeTitle + " " + safeContent);
        if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
        FursuitLog entry = new FursuitLog();
        entry.setFursuitId(fursuitId);
        entry.setOwnerUserId(principal.userId());
        entry.setLogType(type);
        entry.setTitle(safeTitle);
        entry.setContent(safeContent);
        entry.setConventionId(req.conventionId());
        entry.setEventDate(req.eventDate() == null ? LocalDate.now() : req.eventDate());
        entry.setCreatedAt(OffsetDateTime.now());
        logMapper.insert(entry);
        return ApiResponse.ok(entry);
    }

    @GetMapping
    @Operation(summary = "List fursuit logs (CARE_PRIVATE logs are strictly hidden from non-owners)")
    public ApiResponse<List<FursuitLog>> listLogs(@PathVariable Long fursuitId,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        Fursuit s = fursuitMapper.selectById(fursuitId);
        if (s == null || s.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanView(viewerId, role, s.getOwnerUserId(), s.getVisibility(), "APPROVED");

        boolean isOwner = viewerId != null && viewerId.equals(s.getOwnerUserId());
        return ApiResponse.ok(logMapper.selectList(new LambdaQueryWrapper<FursuitLog>()
                .eq(FursuitLog::getFursuitId, fursuitId)
                .eq(!isOwner, FursuitLog::getLogType, "OUTING_PUBLIC")
                .orderByDesc(FursuitLog::getEventDate, FursuitLog::getCreatedAt)));
    }

    public record CreateLogRequest(String logType, @NotBlank @Size(max = 120) String title,
                                   @Size(max = 5000) String content, Long conventionId, LocalDate eventDate) {}
}
