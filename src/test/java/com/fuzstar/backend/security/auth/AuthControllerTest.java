package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.config.SecurityProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.dpop.DpopProofService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AuthControllerTest {
    private AuthService authService;
    private DynamicConfigService configService;
    private RefreshCookieCipher cipher;
    private AuthController controller;

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        configService = mock(DynamicConfigService.class);
        SecurityProperties sec = new SecurityProperties();
        sec.setCookieEncryptionKey("unit-test-cookie-key-material-0123456789");
        cipher = new RefreshCookieCipher(sec, new BootstrapProperties());
        controller = new AuthController(authService, mock(EmailOtpService.class), configService,
                mock(RefreshTokenService.class), cipher, mock(DpopProofService.class));
        when(configService.getString("auth.refresh.transport_mode")).thenReturn("COOKIE_AND_BODY");
        when(configService.getString("auth.refresh.cookie_name")).thenReturn("fs_refresh_token");
        when(configService.getString("auth.refresh.cookie_same_site")).thenReturn("None");
        when(configService.getBoolean("auth.refresh.cookie_secure")).thenReturn(false);
        when(configService.getLong("auth.jwt.refresh_ttl_seconds")).thenReturn(3600L);
    }

    private AuthService.TokenPairResponse pair(String refresh) {
        return new AuthService.TokenPairResponse("access", Instant.now().plusSeconds(60),
                refresh, Instant.now().plusSeconds(3600), "family-1", 5L, "fox", "USER", "ACTIVE");
    }

    @Test
    void loginWritesEncryptedHttpOnlySecureCookieAndNeverPlaintext() {
        when(authService.loginWithPassword("fox", "secret", "ua")).thenReturn(pair("raw-refresh-token"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        controller.login(new AuthController.PasswordLoginRequest("fox", "secret"), "ua", response);

        String header = response.getHeader("Set-Cookie");
        assertThat(header).contains("fs_refresh_token=v1.").doesNotContain("raw-refresh-token")
                .contains("HttpOnly").contains("Secure").contains("SameSite=None").contains("Path=/api/v1/auth");
        String value = header.substring(header.indexOf("fs_refresh_token=") + "fs_refresh_token=".length(),
                header.indexOf(';'));
        assertThat(cipher.decrypt(value)).isEqualTo("raw-refresh-token");
    }

    @Test
    void refreshUsesConfiguredCookieNameAndDecryptsValue() {
        when(configService.getString("auth.refresh.cookie_name")).thenReturn("custom_refresh");
        String encrypted = cipher.encrypt("raw-refresh-token");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("custom_refresh", encrypted));
        when(authService.refresh("raw-refresh-token", "ua")).thenReturn(pair("rotated-token"));

        controller.refresh(null, "ua", request, new MockHttpServletResponse());
        verify(authService).refresh("raw-refresh-token", "ua");
    }

    @Test
    void tamperedCookieIsTreatedAsMissingToken() {
        String encrypted = cipher.encrypt("raw-refresh-token");
        char repl = encrypted.charAt(8) == 'A' ? 'B' : 'A';
        String tampered = encrypted.substring(0, 8) + repl + encrypted.substring(9);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("fs_refresh_token", tampered));
        when(authService.refresh(null, "ua")).thenThrow(new RuntimeException("expected-in-test"));

        try {
            controller.refresh(null, "ua", request, new MockHttpServletResponse());
        } catch (RuntimeException ignored) {
            // expected from mocked authService when token is null
        }
        verify(authService).refresh(null, "ua");
    }

    @Test
    void logoutUsesDecryptedRefreshCookieAndExpiresCookie() {
        String encrypted = cipher.encrypt("raw-refresh-token");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("fs_refresh_token", encrypted));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AuthPrincipal principal = new AuthPrincipal(5L, "fox", "USER", 1, "jti");
        controller.logout(principal, null, request, response);
        verify(authService).logout(principal, "raw-refresh-token", false);
        assertThat(response.getHeader("Set-Cookie")).contains("Max-Age=0");
    }

    @Test
    void cookieRefreshShouldRejectUntrustedOrigin() {
        when(configService.getCsvList("auth.cors.allowed_origins"))
                .thenReturn(java.util.List.of("https://app.fuzzstar.org"));
        String encrypted = cipher.encrypt("raw-refresh-token");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("fs_refresh_token", encrypted));
        request.addHeader("Origin", "https://evil.example");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> controller.refresh(null, "ua", request, new MockHttpServletResponse()))
                .isInstanceOf(com.fuzstar.backend.common.exception.BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(com.fuzstar.backend.common.api.ErrorCode.FORBIDDEN);
        verify(authService, never()).refresh(any(), any());
    }

    @Test
    void cookieLogoutShouldRejectUntrustedOriginWithoutClearingCookie() {
        when(configService.getCsvList("auth.cors.allowed_origins"))
                .thenReturn(java.util.List.of("https://app.fuzzstar.org"));
        String encrypted = cipher.encrypt("raw-refresh-token");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("fs_refresh_token", encrypted));
        request.addHeader("Origin", "https://evil.example");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AuthPrincipal principal = new AuthPrincipal(5L, "fox", "USER", 1, "jti");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> controller.logout(principal, null, request, response))
                .isInstanceOf(com.fuzstar.backend.common.exception.BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(com.fuzstar.backend.common.api.ErrorCode.FORBIDDEN);
        verify(authService, never()).logout(any(), any(), anyBoolean());
        assertThat(response.getHeader("Set-Cookie")).isNull();
    }
}
