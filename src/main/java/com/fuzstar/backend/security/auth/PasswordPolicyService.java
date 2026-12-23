package com.fuzstar.backend.security.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.auth.mapper.UserPasswordHistoryMapper;
import com.fuzstar.backend.security.auth.model.UserPasswordHistory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Enforces password hygiene: rejects common weak passwords, username/email substrings,
 * and reuse of the last N historical password hashes.
 */
@Service
public class PasswordPolicyService {
    private static final Set<String> WEAK_PASSWORDS = Set.of(
            "123456", "12345678", "123456789", "1234567890",
            "password", "password1", "password123", "qwerty", "qwerty123",
            "abc123", "letmein", "admin", "admin123", "iloveyou",
            "fuzzstar", "fuzzstar123", "00000000", "11111111"
    );

    private final UserPasswordHistoryMapper historyMapper;
    private final PasswordEncoder passwordEncoder;
    private final DynamicConfigService configService;

    public PasswordPolicyService(UserPasswordHistoryMapper historyMapper,
                                 PasswordEncoder passwordEncoder,
                                 DynamicConfigService configService) {
        this.historyMapper = historyMapper;
        this.passwordEncoder = passwordEncoder;
        this.configService = configService;
    }

    public void validateNewPassword(Long userId, String username, String email, String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Password must not be blank");
        }
        String lower = rawPassword.toLowerCase(Locale.ROOT);
        if (configService.getBoolean("security.password.reject_weak_list")) {
            if (WEAK_PASSWORDS.contains(lower)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Password is too common and weak");
            }
            if (username != null && username.length() >= 3 && lower.contains(username.toLowerCase(Locale.ROOT))) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Password must not contain your username");
            }
            if (email != null && email.contains("@")) {
                String local = email.substring(0, email.indexOf('@')).toLowerCase(Locale.ROOT);
                if (local.length() >= 3 && lower.contains(local)) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Password must not contain your email name");
                }
            }
        }
        int historyCount = Math.min(10, Math.max(0, configService.getInt("security.password.history_count")));
        if (userId != null && historyCount > 0 && historyMapper != null) {
            List<UserPasswordHistory> recent = historyMapper.selectList(
                    new LambdaQueryWrapper<UserPasswordHistory>()
                            .eq(UserPasswordHistory::getUserId, userId)
                            .orderByDesc(UserPasswordHistory::getCreatedAt)
                            .last("LIMIT " + historyCount));
            for (UserPasswordHistory h : recent) {
                if (h.getPasswordHash() != null && passwordEncoder.matches(rawPassword, h.getPasswordHash())) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                            "Cannot reuse any of your last " + historyCount + " passwords");
                }
            }
        }
    }

    public void recordPasswordHash(Long userId, String encodedHash) {
        if (userId == null || encodedHash == null || encodedHash.isBlank() || historyMapper == null) {
            return;
        }
        UserPasswordHistory entry = new UserPasswordHistory();
        entry.setUserId(userId);
        entry.setPasswordHash(encodedHash);
        entry.setCreatedAt(OffsetDateTime.now());
        historyMapper.insert(entry);
    }
}
