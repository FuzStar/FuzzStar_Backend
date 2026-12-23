package com.fuzstar.backend.security.mfa;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.mfa.mapper.UserRecoveryCodeMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Generates and verifies single-use 25-character (configurable) emergency recovery codes.
 * Codes are formatted in 5-character groups (e.g. XXXXX-XXXXX-XXXXX-XXXXX-XXXXX) and only
 * their SHA-256 hashes are stored in PostgreSQL.
 */
@Service
public class RecoveryCodeService {
    private static final char[] ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRecoveryCodeMapper codeMapper;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    public RecoveryCodeService(UserRecoveryCodeMapper codeMapper, DynamicConfigService configService) {
        this(codeMapper, configService, null);
    }

    @Autowired
    public RecoveryCodeService(UserRecoveryCodeMapper codeMapper,
                               DynamicConfigService configService,
                               @Autowired(required = false) AuditLogService auditLogService) {
        this.codeMapper = codeMapper;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    public static String normalize(String rawCode) {
        if (rawCode == null) return "";
        return rawCode.replace("-", "").replace(" ", "").trim().toUpperCase(Locale.ROOT);
    }

    public static String formatGrouped(String rawCode) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rawCode.length(); i++) {
            if (i > 0 && i % 5 == 0) {
                sb.append('-');
            }
            sb.append(rawCode.charAt(i));
        }
        return sb.toString();
    }

    public static String generateSingleCode(int length) {
        int safeLen = Math.max(15, Math.min(64, length));
        StringBuilder sb = new StringBuilder(safeLen);
        for (int i = 0; i < safeLen; i++) {
            sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return formatGrouped(sb.toString());
    }

    @Transactional
    public List<String> regenerateBatch(Long userId) {
        int length = configService.getInt("auth.recovery_code.length");
        if (length <= 0) length = 25;
        int count = configService.getInt("auth.recovery_code.batch_count");
        if (count <= 0) count = 8;
        count = Math.min(count, 20);

        // Invalidate previous codes for this user
        codeMapper.delete(new LambdaQueryWrapper<UserRecoveryCode>()
                .eq(UserRecoveryCode::getUserId, userId));

        OffsetDateTime now = OffsetDateTime.now();
        List<String> plaintextCodes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String formatted = generateSingleCode(length);
            String normalized = normalize(formatted);
            UserRecoveryCode row = new UserRecoveryCode();
            row.setUserId(userId);
            row.setCodeHash(HashUtils.sha256Hex(normalized));
            row.setCodeHint(normalized.substring(0, 5) + "*****" + normalized.substring(normalized.length() - 4));
            row.setCreatedAt(now);
            codeMapper.insert(row);
            plaintextCodes.add(formatted);
        }
        if (auditLogService != null) {
            auditLogService.record(userId, "RECOVERY_CODES_REGENERATED", "USER", userId,
                    Map.of("count", count, "length", length));
        }
        return plaintextCodes;
    }

    @Transactional
    public boolean verifyAndConsume(Long userId, String candidateCode) {
        String normalized = normalize(candidateCode);
        if (normalized.isEmpty() || normalized.length() > 64) {
            return false;
        }
        byte[] candidateHash = HashUtils.sha256Hex(normalized).getBytes(StandardCharsets.UTF_8);
        List<UserRecoveryCode> unused = codeMapper.selectList(new LambdaQueryWrapper<UserRecoveryCode>()
                .eq(UserRecoveryCode::getUserId, userId)
                .isNull(UserRecoveryCode::getUsedAt));
        for (UserRecoveryCode row : unused) {
            if (row.getCodeHash() != null
                    && MessageDigest.isEqual(candidateHash, row.getCodeHash().getBytes(StandardCharsets.UTF_8))) {
                OffsetDateTime usedAt = OffsetDateTime.now();
                int updated = codeMapper.update(null, new UpdateWrapper<UserRecoveryCode>()
                        .eq("id", row.getId())
                        .eq("user_id", userId)
                        .isNull("used_at")
                        .set("used_at", usedAt));
                if (updated != 1) {
                    return false; // Another concurrent request already consumed this code
                }
                row.setUsedAt(usedAt);
                if (auditLogService != null) {
                    auditLogService.record(userId, "RECOVERY_CODE_USED", "USER", userId,
                            Map.of("hint", row.getCodeHint()));
                }
                return true;
            }
        }
        return false;
    }

    public Map<String, Object> status(Long userId) {
        List<UserRecoveryCode> rows = codeMapper.selectList(new LambdaQueryWrapper<UserRecoveryCode>()
                .eq(UserRecoveryCode::getUserId, userId)
                .orderByAsc(UserRecoveryCode::getCreatedAt));
        long unused = rows.stream().filter(r -> r.getUsedAt() == null).count();
        List<String> hints = rows.stream()
                .filter(r -> r.getUsedAt() == null)
                .map(UserRecoveryCode::getCodeHint)
                .toList();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalCount", rows.size());
        res.put("unusedCount", unused);
        res.put("unusedHints", hints);
        res.put("configuredLength", configService.getInt("auth.recovery_code.length"));
        return res;
    }
}
