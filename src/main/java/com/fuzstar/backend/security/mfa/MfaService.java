package com.fuzstar.backend.security.mfa;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.mfa.mapper.UserMfaTotpMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class MfaService {

    private final UserMfaTotpMapper totpMapper;
    private final RecoveryCodeService recoveryCodeService;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    @Autowired
    public MfaService(UserMfaTotpMapper totpMapper,
                      RecoveryCodeService recoveryCodeService,
                      DynamicConfigService configService,
                      @Autowired(required = false) AuditLogService auditLogService) {
        this.totpMapper = totpMapper;
        this.recoveryCodeService = recoveryCodeService;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    public Map<String, Object> setupTotp(Long userId, String accountLabel) {
        if (!configService.getBoolean("feature.mfa_totp.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "TOTP MFA is currently disabled");
        }
        String secret = TotpUtil.generateSecretBase32(20);
        String issuer = configService.getString("auth.totp.issuer");
        UserMfaTotp existing = totpMapper.selectById(userId);
        UserMfaTotp row = existing != null ? existing : new UserMfaTotp();
        row.setUserId(userId);
        row.setSecretBase32(secret);
        row.setEnabled(false);
        row.setUpdatedAt(OffsetDateTime.now());
        if (existing == null) {
            totpMapper.insert(row);
        } else {
            totpMapper.updateById(row);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("secretBase32", secret);
        res.put("otpAuthUri", TotpUtil.buildOtpAuthUri(issuer, accountLabel, secret));
        return res;
    }

    @Transactional
    public Map<String, Object> enableTotp(Long userId, String totpCode) {
        UserMfaTotp row = totpMapper.selectById(userId);
        if (row == null || row.getSecretBase32() == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "TOTP setup not initiated");
        }
        if (!TotpUtil.verifyCode(row.getSecretBase32(), totpCode)) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Invalid TOTP verification code");
        }
        OffsetDateTime now = OffsetDateTime.now();
        row.setEnabled(true);
        row.setVerifiedAt(now);
        row.setUpdatedAt(now);
        totpMapper.updateById(row);

        List<String> recoveryCodes = recoveryCodeService.regenerateBatch(userId);
        if (auditLogService != null) {
            auditLogService.record(userId, "MFA_TOTP_ENABLED", "USER", userId, Map.of());
        }
        return Map.of("enabled", true, "recoveryCodes", recoveryCodes);
    }

    @Transactional
    public void disableTotp(Long userId, String totpOrRecoveryCode) {
        UserMfaTotp row = totpMapper.selectById(userId);
        if (row == null || !Boolean.TRUE.equals(row.getEnabled())) {
            return;
        }
        boolean ok = TotpUtil.verifyCode(row.getSecretBase32(), totpOrRecoveryCode)
                || recoveryCodeService.verifyAndConsume(userId, totpOrRecoveryCode);
        if (!ok) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "Invalid TOTP or recovery code");
        }
        row.setEnabled(false);
        row.setUpdatedAt(OffsetDateTime.now());
        totpMapper.updateById(row);
        if (auditLogService != null) {
            auditLogService.record(userId, "MFA_TOTP_DISABLED", "USER", userId, Map.of());
        }
    }

    public Map<String, Object> status(Long userId) {
        UserMfaTotp row = totpMapper.selectById(userId);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totpEnabled", row != null && Boolean.TRUE.equals(row.getEnabled()));
        res.put("verifiedAt", row == null ? null : row.getVerifiedAt());
        res.put("recoveryCodes", recoveryCodeService.status(userId));
        return res;
    }
}
