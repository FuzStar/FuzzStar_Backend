package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.AuthStateCache;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.InviteCodeMapper;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AuthServiceTest {
    private UserMapper userMapper;
    private PasswordEncoder passwordEncoder;
    private JwtTokenService jwtTokenService;
    private RefreshTokenService refreshTokenService;
    private AuditLogService auditService;
    private AuthService service;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        passwordEncoder = mock(PasswordEncoder.class);
        jwtTokenService = mock(JwtTokenService.class);
        refreshTokenService = mock(RefreshTokenService.class);
        auditService = mock(AuditLogService.class);
        when(passwordEncoder.encode(anyString())).thenReturn("dummy-hash");
        service = new AuthService(userMapper, mock(UserPrivacySettingMapper.class), mock(InviteCodeMapper.class),
                passwordEncoder, jwtTokenService, refreshTokenService, mock(EmailOtpService.class),
                mock(DynamicConfigService.class), mock(AuthStateCache.class), auditService,
                mock(com.fuzstar.backend.security.mfa.MfaService.class));
    }

    @Test
    void unknownUserStillPerformsDummyPasswordCheckAndFailsGenerically() {
        when(userMapper.findByUsernameActive("ghost")).thenReturn(null);
        when(passwordEncoder.matches("guess", "dummy-hash")).thenReturn(false);
        assertThatThrownBy(() -> service.loginWithPassword("ghost", "guess", "ua"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_CREDENTIALS);
        verify(passwordEncoder).matches("guess", "dummy-hash");
        verifyNoInteractions(jwtTokenService, refreshTokenService);
    }

    @Test
    void emailLoginNormalizesIdentifierAndAudits() {
        User user = new User();
        user.setId(5L); user.setUsername("fox"); user.setEmail("fox@example.com");
        user.setPasswordHash("real-hash"); user.setStatus("ACTIVE"); user.setRole("USER"); user.setSecurityVersion(1);
        when(userMapper.findByEmailActive("fox@example.com")).thenReturn(user);
        when(passwordEncoder.matches("secret", "real-hash")).thenReturn(true);
        when(jwtTokenService.issueAccessToken(user)).thenReturn(
                new JwtTokenService.IssuedAccessToken("access", "jti", Instant.now().plusSeconds(60)));
        when(refreshTokenService.issueNewFamily(eq(5L), anyString(), isNull())).thenReturn(
                new RefreshTokenService.IssuedRefreshToken("refresh", "fam", Instant.now().plusSeconds(600)));

        AuthService.TokenPairResponse pair = service.loginWithPassword("  FOX@Example.com ", "secret", null);
        assertThat(pair.userId()).isEqualTo(5L);
        assertThat(pair.accessToken()).isEqualTo("access");
        verify(auditService).record(eq(5L), eq("LOGIN_PASSWORD"), eq("USER"), eq("5"), anyMap());
    }
}
