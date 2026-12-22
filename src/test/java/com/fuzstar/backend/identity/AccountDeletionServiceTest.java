package com.fuzstar.backend.identity;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.AccountDeletionRequestMapper;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.AccountDeletionRequest;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.security.auth.EmailOtpService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AccountDeletionServiceTest {

    private AccountDeletionRequestMapper deletionMapper;
    private UserMapper userMapper;
    private DynamicConfigService configService;
    private PasswordEncoder passwordEncoder;
    private EmailOtpService otpService;
    private RefreshTokenService refreshTokenService;
    private AccountDeletionService service;

    @BeforeEach
    void setUp() {
        deletionMapper = mock(AccountDeletionRequestMapper.class);
        userMapper = mock(UserMapper.class);
        configService = mock(DynamicConfigService.class);
        passwordEncoder = mock(PasswordEncoder.class);
        otpService = mock(EmailOtpService.class);
        refreshTokenService = mock(RefreshTokenService.class);
        when(configService.getString("deletion.disclaimer_version")).thenReturn("2026-12-v1");
        when(configService.getInt("deletion.cooling_off_days")).thenReturn(7);
        service = new AccountDeletionService(
                deletionMapper, userMapper, configService, passwordEncoder, otpService, refreshTokenService);
    }

    @Test
    void shouldRejectWhenDisclaimerNotAcceptedOrOutdated() {
        assertThatThrownBy(() -> service.requestDeletion(1L, "old-v0", true, "PASSWORD", "secret", "127.0.0.1"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DISCLAIMER_NOT_ACCEPTED);

        assertThatThrownBy(() -> service.requestDeletion(1L, "2026-12-v1", false, "PASSWORD", "secret", "127.0.0.1"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DISCLAIMER_NOT_ACCEPTED);
    }

    @Test
    void shouldEnterCoolingOffRevokeAllSessionsAndAllowCancel() {
        User u = new User();
        u.setId(7L);
        u.setEmail("fox@example.com");
        u.setPasswordHash("hashed");
        u.setStatus("ACTIVE");
        u.setSecurityVersion(2);
        when(userMapper.selectById(7L)).thenReturn(u);
        when(passwordEncoder.matches("pw", "hashed")).thenReturn(true);

        AccountDeletionRequest req = service.requestDeletion(7L, "2026-12-v1", true, "PASSWORD", "pw", "127.0.0.1");
        assertThat(req.getStatus()).isEqualTo("COOLING_OFF");
        assertThat(u.getStatus()).isEqualTo("PENDING_DELETION");
        assertThat(u.getSecurityVersion()).isEqualTo(3);
        verify(refreshTokenService).revokeAllForUser(7L);
        verify(deletionMapper).insert(any(AccountDeletionRequest.class));

        when(deletionMapper.selectOne(any())).thenReturn(req);
        service.cancelDeletion(7L, "PASSWORD", "pw");
        assertThat(u.getStatus()).isEqualTo("ACTIVE");
        assertThat(req.getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    void shouldAnonymizeDueAccounts() {
        AccountDeletionRequest due = new AccountDeletionRequest();
        due.setId(50L);
        due.setUserId(8L);
        due.setStatus("COOLING_OFF");
        due.setExecuteAfter(OffsetDateTime.now().minusMinutes(1));
        when(deletionMapper.selectList(any())).thenReturn(List.of(due));

        User u = new User();
        u.setId(8L);
        u.setUsername("real_fox");
        u.setEmail("real@example.com");
        u.setPasswordHash("secret");
        u.setStatus("PENDING_DELETION");
        u.setSecurityVersion(1);
        when(userMapper.selectById(8L)).thenReturn(u);

        service.executeDueDeletions();
        assertThat(u.getStatus()).isEqualTo("DELETED");
        assertThat(u.getUsername()).isEqualTo("deleted_8");
        assertThat(u.getEmail()).isEqualTo("deleted_8@invalid.local");
        assertThat(u.getPasswordHash()).isNull();
        assertThat(u.getDeletedAt()).isNotNull();
        assertThat(due.getStatus()).isEqualTo("COMPLETED");
        verify(refreshTokenService).revokeAllForUser(8L);
    }
}
