package com.fuzstar.backend.security.idp;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.stepup.StepUpAuthService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/oidc/clients")
@PreAuthorize("@rbac.hasPerm('oidc:manage')")
@Tag(name = "OAuth 2.1 / OIDC Client Admin")
public class OidcClientAdminController {

    private final RegisteredClientRepository clientRepository;
    private final PasswordEncoder passwordEncoder;
    private final StepUpAuthService stepUpAuthService;

    public OidcClientAdminController(RegisteredClientRepository clientRepository,
                                     PasswordEncoder passwordEncoder,
                                     StepUpAuthService stepUpAuthService) {
        this.clientRepository = clientRepository;
        this.passwordEncoder = passwordEncoder;
        this.stepUpAuthService = stepUpAuthService;
    }

    public ApiResponse<Map<String, Object>> register(RegisterClientRequest req) {
        return register(req, null);
    }

    @PostMapping
    @Operation(summary = "Register an OAuth 2.1 + OIDC client (strictly enforces PKCE and exact redirect URIs)")
    public ApiResponse<Map<String, Object>> register(@Valid @RequestBody RegisterClientRequest req,
                                                     @AuthenticationPrincipal AuthPrincipal principal) {
        if (stepUpAuthService != null && principal != null) {
            stepUpAuthService.enforceIfConfigured(principal.userId());
        }
        String clientId = req.clientId().trim();
        if (clientRepository.findByClientId(clientId) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "OAuth2 clientId already exists");
        }
        for (String uri : req.redirectUris()) {
            validateExactRedirectUri(uri);
        }

        boolean publicClient = req.clientSecret() == null || req.clientSecret().isBlank();
        if (req.scopes() != null) {
            for (String scope : req.scopes()) {
                if (scope == null || !scope.matches("^[a-z0-9._-]{1,64}$")) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid OAuth2 scope");
                }
            }
        }
        RegisteredClient.Builder builder = RegisteredClient.withId(UUID.randomUUID().toString())
                .clientId(clientId)
                .clientName(req.clientName().trim())
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .clientAuthenticationMethod(publicClient
                        ? ClientAuthenticationMethod.NONE
                        : ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .clientSettings(ClientSettings.builder()
                        .requireProofKey(true) // Mandatory OAuth 2.1 PKCE
                        .requireAuthorizationConsent(true)
                        .build())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(Duration.ofMinutes(15))
                        .refreshTokenTimeToLive(Duration.ofDays(14))
                        .reuseRefreshTokens(false)
                        .build());

        if (!publicClient) {
            builder.clientSecret(passwordEncoder.encode(req.clientSecret()));
        }
        req.redirectUris().forEach(builder::redirectUri);
        List<String> scopes = (req.scopes() == null || req.scopes().isEmpty())
                ? List.of("openid", "profile", "email") : req.scopes();
        scopes.forEach(builder::scope);

        RegisteredClient saved = builder.build();
        clientRepository.save(saved);

        return ApiResponse.ok(Map.of(
                "id", saved.getId(),
                "clientId", saved.getClientId(),
                "clientName", saved.getClientName(),
                "publicClient", publicClient,
                "requireProofKey", true,
                "redirectUris", saved.getRedirectUris(),
                "scopes", saved.getScopes()
        ));
    }

    @GetMapping("/{clientId}")
    public ApiResponse<Map<String, Object>> get(@PathVariable String clientId) {
        RegisteredClient rc = clientRepository.findByClientId(clientId);
        if (rc == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "OAuth2 client not found");
        }
        return ApiResponse.ok(Map.of(
                "id", rc.getId(),
                "clientId", rc.getClientId(),
                "clientName", rc.getClientName(),
                "redirectUris", rc.getRedirectUris(),
                "scopes", rc.getScopes(),
                "requireProofKey", rc.getClientSettings().isRequireProofKey()
        ));
    }

    private void validateExactRedirectUri(String raw) {
        if (raw == null || raw.isBlank() || raw.contains("*")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Wildcard or blank redirect_uri is forbidden");
        }
        URI uri;
        try {
            uri = URI.create(raw.trim());
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Malformed redirect_uri: " + raw);
        }
        if (uri.getUserInfo() != null || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "redirect_uri must have a host and must not contain userinfo");
        }
        String scheme = uri.getScheme();
        if ("http".equalsIgnoreCase(scheme)) {
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
            if (!"localhost".equals(host) && !"127.0.0.1".equals(host)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "Non-localhost redirect_uri must use HTTPS: " + raw);
            }
        } else if (!"https".equalsIgnoreCase(scheme)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported redirect_uri scheme: " + scheme);
        }
        if (uri.getFragment() != null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "redirect_uri must not contain fragment");
        }
    }

    public record RegisterClientRequest(
            @NotBlank @Size(max = 100) @Pattern(regexp = "^[A-Za-z0-9._-]+$") String clientId,
            @NotBlank @Size(max = 150) String clientName,
            @Size(max = 200) String clientSecret,
            @NotEmpty @Size(max = 20) List<@NotBlank @Size(max = 500) String> redirectUris,
            @Size(max = 20) List<String> scopes
    ) {}
}
