package com.fuzstar.backend.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.mapper.SensitiveWordMapper;
import com.fuzstar.backend.moderation.model.SensitiveWord;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class AdminOpsToolkitService {

    private final UserMapper userMapper;
    private final RefreshTokenService refreshTokenService;
    private final AuditLogService auditLogService;
    private final SensitiveWordMapper sensitiveWordMapper;

    public AdminOpsToolkitService(UserMapper userMapper,
                                  RefreshTokenService refreshTokenService,
                                  AuditLogService auditLogService,
                                  SensitiveWordMapper sensitiveWordMapper) {
        this.userMapper = userMapper;
        this.refreshTokenService = refreshTokenService;
        this.auditLogService = auditLogService;
        this.sensitiveWordMapper = sensitiveWordMapper;
    }

    public Map<String, Object> user360(Long userId) {
        User u = userMapper.selectById(userId);
        if (u == null) {
            return Map.of("found", false);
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
        return data;
    }

    public Map<String, Object> dryRun(String rawText) {
        String text = rawText == null ? "" : rawText.toLowerCase(Locale.ROOT);
        List<SensitiveWord> words = sensitiveWordMapper.selectList(
                new LambdaQueryWrapper<SensitiveWord>().eq(SensitiveWord::getEnabled, true));
        List<String> hits = new ArrayList<>();
        for (SensitiveWord w : words) {
            if (w.getWord() != null && !w.getWord().isBlank() && text.contains(w.getWord().toLowerCase(Locale.ROOT))) {
                hits.add(w.getWord());
            }
        }
        return Map.of("matched", !hits.isEmpty(), "hits", hits, "checkedRuleCount", words.size());
    }

    public Map<String, Object> batchImport(List<String> words, String rawAction) {
        int inserted = 0;
        if (words != null) {
            String action = rawAction == null || rawAction.isBlank() ? "FLAG" : rawAction.trim().toUpperCase(Locale.ROOT);
            for (String raw : words) {
                if (raw == null || raw.isBlank()) continue;
                SensitiveWord w = new SensitiveWord();
                w.setWord(raw.trim());
                w.setAction(action);
                w.setEnabled(true);
                w.setCreatedAt(OffsetDateTime.now());
                sensitiveWordMapper.insert(w);
                inserted++;
            }
        }
        return Map.of("inserted", inserted);
    }
}
