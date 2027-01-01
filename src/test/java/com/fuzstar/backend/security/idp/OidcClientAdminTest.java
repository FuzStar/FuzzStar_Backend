package com.fuzstar.backend.security.idp;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.security.stepup.StepUpAuthService;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OidcClientAdminTest {

    @Test
    void shouldRejectWildcardRedirectUri() {
        RegisteredClientRepository repo = mock(RegisteredClientRepository.class);
        OidcClientAdminController controller = new OidcClientAdminController(
                repo, mock(PasswordEncoder.class), mock(StepUpAuthService.class));

        OidcClientAdminController.RegisterClientRequest req = new OidcClientAdminController.RegisterClientRequest(
                "react-spa", "React SPA", null, List.of("https://*.example.com/cb"), List.of("openid"));

        assertThatThrownBy(() -> controller.register(req))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void shouldRegisterPkceOAuth2Client() {
        RegisteredClientRepository repo = mock(RegisteredClientRepository.class);
        OidcClientAdminController controller = new OidcClientAdminController(
                repo, mock(PasswordEncoder.class), mock(StepUpAuthService.class));

        OidcClientAdminController.RegisterClientRequest req = new OidcClientAdminController.RegisterClientRequest(
                "react-spa", "React SPA", null,
                List.of("https://app.fuzzstar.example/callback"), List.of("openid", "profile"));

        Map<String, Object> data = controller.register(req).data();
        assertThat(data.get("clientId")).isEqualTo("react-spa");
        assertThat(data.get("publicClient")).isEqualTo(true);
        assertThat(data.get("requireProofKey")).isEqualTo(true);
        verify(repo).save(any(RegisteredClient.class));
    }
}
