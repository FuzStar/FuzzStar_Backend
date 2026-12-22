package com.fuzstar.backend.security.idp;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "OAuth 2.1 / OIDC Client Admin")
public class OidcClientAdminController {

    private final RegisteredClientRepository clientRepository;
    private final PasswordEncoder passwordEncoder;

    public OidcClientAdminController(RegisteredClientRepository clientRepository, PasswordEncoder passwordEncoder) {
        this.clientRepository = clientRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @PostMapping
    @Operation(summary = "Register an OAuth 2.1 + OIDC client (strictly enforces PKCE and exact redirect URIs)")
    public ApiResponse<Map<String, Object>> register(@Valid @RequestBody RegisterClientRequest req) {
        if (clientRepository.findByClientId(req.clientId()) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "OAuth2 clientId already exists");
        }
        for (String uri : req.redirectUris()) {
            validateExactRedirectUri(uri);
        }

        boolean publicClient = req.clientSecret() == null || req.clientSecret().isBlank();
        RegisteredClient.Builder builder = RegisteredClient.withId(UUID.randomUUID().toString())
                .clientId(req.clientId().trim())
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
            @NotBlank String clientId,
            @NotBlank String clientName,
            String clientSecret,
            @NotEmpty List<String> redirectUris,
            List<String> scopes
    ) {}
}
