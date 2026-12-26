package com.fuzstar.backend.platform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.mapper.SensitiveWordMapper;
import com.fuzstar.backend.moderation.model.SensitiveWord;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/v1/admin/ops")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin - 360 Diagnostics & Sensitive Word Dry-Run")
public class AdminOpsToolkitController {

    private final UserMapper userMapper;
    private final RefreshTokenService refreshTokenService;
    private final AuditLogService auditLogService;
    private final SensitiveWordMapper sensitiveWordMapper;

    public AdminOpsToolkitController(UserMapper userMapper,
                                     RefreshTokenService refreshTokenService,
                                     AuditLogService auditLogService,
                                     SensitiveWordMapper sensitiveWordMapper) {
        this.userMapper = userMapper;
        this.refreshTokenService = refreshTokenService;
        this.auditLogService = auditLogService;
        this.sensitiveWordMapper = sensitiveWordMapper;
    }

    @GetMapping("/users/{userId}/360")
    @Operation(summary = "Masked 360 diagnostic view for user support & appeal reviews")
    public ApiResponse<Map<String, Object>> user360(@PathVariable Long userId) {
        User u = userMapper.selectById(userId);
        if (u == null) {
            return ApiResponse.ok(Map.of("found", false));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("found", true);
        data.put("userId", u.getId());
        data.put("username", u.getUsername());
        data.put("emailMasked", PiiProtectionService.maskEmail(u.getEmail()));
        data.put("status", u.getStatus());
        data.put("role", u.getRole());
        data.put("activeSessionCount", refreshTokenService.listActiveFamilies(userId).size());
        data.put("lastLoginAt", u.getLastLoginAt());
        data.put("recentAudits", auditLogService.listRecentForUser(userId, 5));
        return ApiResponse.ok(data);
    }

    @PostMapping("/sensitive-words/dry-run")
    @Operation(summary = "Test sample text against active sensitive words before publishing changes")
    public ApiResponse<Map<String, Object>> dryRun(@RequestBody DryRunRequest req) {
        String text = req == null || req.text() == null ? "" : req.text().toLowerCase(Locale.ROOT);
        List<SensitiveWord> words = sensitiveWordMapper.selectList(
                new LambdaQueryWrapper<SensitiveWord>().eq(SensitiveWord::getEnabled, true));
        List<String> hits = new ArrayList<>();
        for (SensitiveWord w : words) {
            if (w.getWord() != null && !w.getWord().isBlank() && text.contains(w.getWord().toLowerCase(Locale.ROOT))) {
                hits.add(w.getWord());
            }
        }
        return ApiResponse.ok(Map.of("matched", !hits.isEmpty(), "hits", hits, "checkedRuleCount", words.size()));
    }

    @PostMapping("/sensitive-words/batch-import")
    public ApiResponse<Map<String, Object>> batchImport(@RequestBody BatchImportRequest req) {
        int inserted = 0;
        if (req != null && req.words() != null) {
            for (String raw : req.words()) {
                if (raw == null || raw.isBlank()) continue;
                SensitiveWord w = new SensitiveWord();
                w.setWord(raw.trim());
                w.setAction(req.action() == null || req.action().isBlank() ? "FLAG" : req.action().trim().toUpperCase(Locale.ROOT));
                w.setEnabled(true);
                w.setCreatedAt(OffsetDateTime.now());
                sensitiveWordMapper.insert(w);
                inserted++;
            }
        }
        return ApiResponse.ok(Map.of("inserted", inserted));
    }

    public record DryRunRequest(String text) {}
    public record BatchImportRequest(List<String> words, String action) {}
}
