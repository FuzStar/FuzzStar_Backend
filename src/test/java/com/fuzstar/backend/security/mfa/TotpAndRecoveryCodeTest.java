package com.fuzstar.backend.security.mfa;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.mfa.mapper.UserRecoveryCodeMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TotpAndRecoveryCodeTest {

    @Test
    void totpGenerateVerifyAndOtpAuthUriShouldWork() {
        String secret = TotpUtil.generateSecretBase32(20);
        long now = Instant.now().getEpochSecond();
        String code = TotpUtil.generateCode(secret, now);

        assertThat(code).matches("^\\d{6}$");
        assertThat(TotpUtil.verifyCode(secret, code, now, 1)).isTrue();
        assertThat(TotpUtil.verifyCode(secret, code, now + 30, 1)).isTrue();
        assertThat(TotpUtil.verifyCode(secret, "000000".equals(code) ? "111111" : "000000", now, 0)).isFalse();

        String uri = TotpUtil.buildOtpAuthUri("FuzzStar", "fox_user", secret);
        assertThat(uri).startsWith("otpauth://totp/FuzzStar:fox_user?secret=" + secret);
    }

    @Test
    void recoveryCodesShouldDefaultTo25CharsAndVerifySingleUse() {
        UserRecoveryCodeMapper mapper = mock(UserRecoveryCodeMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getInt("auth.recovery_code.length")).thenReturn(25);
        when(cfg.getInt("auth.recovery_code.batch_count")).thenReturn(4);

        RecoveryCodeService svc = new RecoveryCodeService(mapper, cfg);
        List<String> codes = svc.regenerateBatch(10L);

        assertThat(codes).hasSize(4);
        for (String c : codes) {
            assertThat(c).matches("^[2-9A-HJ-NP-Z]{5}(-[2-9A-HJ-NP-Z]{5}){4}$");
            assertThat(RecoveryCodeService.normalize(c)).hasSize(25);
        }

        ArgumentCaptor<UserRecoveryCode> captor = ArgumentCaptor.forClass(UserRecoveryCode.class);
        verify(mapper, times(4)).insert(captor.capture());
        List<UserRecoveryCode> stored = captor.getAllValues();

        when(mapper.selectList(any())).thenReturn(stored);
        when(mapper.update(isNull(), any(UpdateWrapper.class))).thenReturn(1);
        String firstLower = codes.get(0).toLowerCase().replace("-", " ");
        assertThat(svc.verifyAndConsume(10L, firstLower)).isTrue();
        verify(mapper).update(isNull(), any(UpdateWrapper.class));
        assertThat(stored.get(0).getUsedAt()).isNotNull();

        assertThat(svc.verifyAndConsume(10L, "WRONG-CODE0-00000-00000-00000")).isFalse();
    }
}
