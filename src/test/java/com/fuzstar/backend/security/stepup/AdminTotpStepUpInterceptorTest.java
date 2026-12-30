package com.fuzstar.backend.security.stepup;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminTotpStepUpInterceptorTest {

    private DynamicConfigService configService;
    private StepUpAuthService stepUpAuthService;
    private AdminTotpStepUpInterceptor interceptor;

    @BeforeEach
    void setUp() {
        configService = mock(DynamicConfigService.class);
        stepUpAuthService = mock(StepUpAuthService.class);
        interceptor = new AdminTotpStepUpInterceptor(configService, stepUpAuthService);

        when(configService.getBoolean("security.admin.require_totp")).thenReturn(true);
        when(configService.getBoolean("security.admin.require_totp_for_writes_only")).thenReturn(true);
        when(configService.getCsvList("security.admin.require_totp_for_prefixes"))
                .thenReturn(List.of("/api/v1/admin/configs", "/api/v1/admin/roles"));

        AuthPrincipal admin = new AuthPrincipal(1L, "admin", "ADMIN", 1, null);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(admin, null, admin.authorities().stream()
                        .map(org.springframework.security.core.authority.SimpleGrantedAuthority::new).toList()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldBypassWhenConfigDisabledOrSafeGetOrUnmatchedPrefix() {
        MockHttpServletResponse res = new MockHttpServletResponse();

        // Safe GET bypassed when writes_only=true
        MockHttpServletRequest getReq = new MockHttpServletRequest("GET", "/api/v1/admin/configs");
        assertThat(interceptor.preHandle(getReq, res, new Object())).isTrue();

        // Unmatched prefix bypassed
        MockHttpServletRequest otherReq = new MockHttpServletRequest("POST", "/api/v1/admin/badges");
        assertThat(interceptor.preHandle(otherReq, res, new Object())).isTrue();

        // Disabled toggle bypassed
        when(configService.getBoolean("security.admin.require_totp")).thenReturn(false);
        MockHttpServletRequest putReq = new MockHttpServletRequest("PUT", "/api/v1/admin/configs/foo");
        assertThat(interceptor.preHandle(putReq, res, new Object())).isTrue();
    }

    @Test
    void shouldEnforceTotpStepUpOnProtectedAdminWrites() {
        MockHttpServletRequest putReq = new MockHttpServletRequest("PUT", "/api/v1/admin/configs/foo");
        MockHttpServletResponse res = new MockHttpServletResponse();

        doThrow(new BusinessException(ErrorCode.STEP_UP_REQUIRED, "Recent TOTP step-up verification is required"))
                .when(stepUpAuthService).requireTotpStepUp(1L);

        assertThatThrownBy(() -> interceptor.preHandle(putReq, res, new Object()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.STEP_UP_REQUIRED);
        verify(stepUpAuthService).requireTotpStepUp(1L);
    }

    @Test
    void shouldEnforceOnGetWhenWritesOnlyDisabledAndBypassNonAdminPaths() {
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockHttpServletRequest publicReq = new MockHttpServletRequest("POST", "/api/v1/artworks");
        assertThat(interceptor.preHandle(publicReq, res, new Object())).isTrue();

        when(configService.getBoolean("security.admin.require_totp_for_writes_only")).thenReturn(false);
        MockHttpServletRequest getReq = new MockHttpServletRequest("GET", "/api/v1/admin/configs");
        doThrow(new BusinessException(ErrorCode.STEP_UP_REQUIRED))
                .when(stepUpAuthService).requireTotpStepUp(1L);
        assertThatThrownBy(() -> interceptor.preHandle(getReq, res, new Object()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.STEP_UP_REQUIRED);

        when(configService.getCsvList("security.admin.require_totp_for_prefixes")).thenReturn(List.of());
        assertThat(interceptor.preHandle(getReq, res, new Object())).isTrue();
    }
}
