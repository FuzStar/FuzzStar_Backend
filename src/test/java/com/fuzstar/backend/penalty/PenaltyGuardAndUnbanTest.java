package com.fuzstar.backend.penalty;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.penalty.mapper.PenaltyAppealMapper;
import com.fuzstar.backend.penalty.mapper.PenaltyPledgeMapper;
import com.fuzstar.backend.penalty.mapper.UserPenaltyMapper;
import com.fuzstar.backend.penalty.model.PenaltyAppeal;
import com.fuzstar.backend.penalty.model.UserPenalty;
import com.fuzstar.backend.security.auth.EmailOtpService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PenaltyGuardAndUnbanTest {

    @Test
    void guardShouldEnforceBanMuteFeatureRestrictionAndLazyExpiry() {
        UserPenaltyMapper mapper = mock(UserPenaltyMapper.class);
        PenaltyGuardService guard = new PenaltyGuardService(mapper);

        UserPenalty expired = new UserPenalty();
        expired.setId(1L);
        expired.setUserId(9L);
        expired.setPenaltyType("MUTE");
        expired.setStatus("ACTIVE");
        expired.setExpiresAt(OffsetDateTime.now().minusSeconds(10));

        UserPenalty activeRestrict = new UserPenalty();
        activeRestrict.setId(2L);
        activeRestrict.setUserId(9L);
        activeRestrict.setPenaltyType("FEATURE_RESTRICTION");
        activeRestrict.setRestrictedFeatures(List.of("UPLOAD_MEDIA"));
        activeRestrict.setStatus("ACTIVE");

        when(mapper.selectList(any())).thenReturn(List.of(expired, activeRestrict));

        // Expired mute should not throw and should be updated to EXPIRED
        guard.assertNotMuted(9L);
        assertThat(expired.getStatus()).isEqualTo("EXPIRED");
        verify(mapper).updateById(expired);

        // Restricted feature should throw FEATURE_RESTRICTED
        assertThatThrownBy(() -> guard.assertFeatureAllowed(9L, "UPLOAD_MEDIA"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FEATURE_RESTRICTED);

        // Unrelated feature should pass
        guard.assertFeatureAllowed(9L, "COMMENT");
    }

    @Test
    void verificationPasswordResetAndAppealUnbanShouldLiftPenalty() {
        UserPenaltyMapper penaltyMapper = mock(UserPenaltyMapper.class);
        PenaltyAppealMapper appealMapper = mock(PenaltyAppealMapper.class);
        UserMapper userMapper = mock(UserMapper.class);
        EmailOtpService otpService = mock(EmailOtpService.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        RefreshTokenService refreshService = mock(RefreshTokenService.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getInt("auth.password.min_length")).thenReturn(8);
        when(cfg.getInt("auth.password.max_length")).thenReturn(128);
        when(encoder.encode("newStrongPass!")).thenReturn("encoded-pw");

        PenaltyService service = new PenaltyService(
                penaltyMapper, appealMapper, mock(PenaltyPledgeMapper.class),
                userMapper, refreshService, otpService, encoder, cfg);

        User u = new User();
        u.setId(5L);
        u.setEmail("u@example.com");
        u.setSecurityVersion(1);
        when(userMapper.selectById(5L)).thenReturn(u);

        UserPenalty pVerify = new UserPenalty();
        pVerify.setId(11L);
        pVerify.setUserId(5L);
        pVerify.setStatus("ACTIVE");
        pVerify.setUnbanMethods(List.of("VERIFICATION", "PASSWORD_RESET", "APPEAL"));
        when(penaltyMapper.selectById(11L)).thenReturn(pVerify);

        // Verification unban
        UserPenalty lifted = service.unbanByVerification(11L, 5L, "123456");
        assertThat(lifted.getStatus()).isEqualTo("LIFTED");
        assertThat(lifted.getLiftedByMethod()).isEqualTo("VERIFICATION");

        // Password reset unban
        pVerify.setStatus("ACTIVE");
        UserPenalty liftedPw = service.unbanByPasswordReset(11L, 5L, "654321", "newStrongPass!");
        assertThat(liftedPw.getStatus()).isEqualTo("LIFTED");
        assertThat(liftedPw.getLiftedByMethod()).isEqualTo("PASSWORD_RESET");
        assertThat(u.getSecurityVersion()).isEqualTo(2);
        verify(refreshService).revokeAllForUser(5L);

        // Appeal approve unban
        pVerify.setStatus("ACTIVE");
        PenaltyAppeal appeal = new PenaltyAppeal();
        appeal.setId(77L);
        appeal.setPenaltyId(11L);
        appeal.setStatus("PENDING");
        when(appealMapper.selectById(77L)).thenReturn(appeal);
        service.reviewAppeal(77L, true, "Approved after check", 1L);
        assertThat(appeal.getStatus()).isEqualTo("APPROVED");
        assertThat(pVerify.getStatus()).isEqualTo("LIFTED");
        assertThat(pVerify.getLiftedByMethod()).isEqualTo("APPEAL");
    }
}
