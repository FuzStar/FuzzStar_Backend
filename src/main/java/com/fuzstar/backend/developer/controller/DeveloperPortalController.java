package com.fuzstar.backend.developer.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.developer.model.DeveloperApiKey;
import com.fuzstar.backend.developer.model.DeveloperApp;
import com.fuzstar.backend.developer.model.DeveloperWebhookDelivery;
import com.fuzstar.backend.developer.service.DeveloperPortalService;
import com.fuzstar.backend.developer.service.DeveloperWebhookService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/developer")
@Tag(name = "Developer Center & OAuth 2.1 Self-Service")
public class DeveloperPortalController {

    private final DeveloperPortalService service;
    private final DynamicConfigService configService;
    private final DeveloperWebhookService webhookService;

    public DeveloperPortalController(DeveloperPortalService service,
                                     DynamicConfigService configService,
                                     DeveloperWebhookService webhookService) {
        this.service = service;
        this.configService = configService;
        this.webhookService = webhookService;
    }

    @GetMapping("/oauth2/guide")
    @Operation(summary = "Public OAuth 2.1 / OIDC integration guide and allowed scopes")
    public ApiResponse<Map<String, Object>> oauth2Guide() {
        return ApiResponse.ok(Map.of(
                "discoveryUrl", "/.well-known/openid-configuration",
                "jwksUrl", "/.well-known/jwks.json",
                "authorizationEndpoint", "/oauth2/authorize",
                "tokenEndpoint", "/oauth2/token",
                "pkceRequired", true,
                "allowedOauthScopes", configService.getCsvList("developer.allowed_oauth_scopes"),
                "allowedApiScopes", configService.getCsvList("developer.allowed_api_scopes"),
                "openApiBasePath", "/api/open/v1"
        ));
    }

    @PostMapping("/apps")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create a developer app and auto-register an OAuth 2.1 PKCE client")
    public ApiResponse<Map<String, Object>> createApp(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @Valid @RequestBody CreateAppRequest req) {
        return ApiResponse.ok(service.createApp(
                principal.userId(), req.appName(), req.description(), req.homepageUrl(),
                req.redirectUris(), req.scopes(), req.appType(), req.webhookUrl()));
    }

    @GetMapping("/apps")
    public ApiResponse<List<DeveloperApp>> listApps(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.listMyApps(principal.userId()));
    }

    @DeleteMapping("/apps/{appId}")
    public ApiResponse<Void> revokeApp(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long appId) {
        service.revokeApp(appId, principal.userId());
        return ApiResponse.ok();
    }

    @PostMapping("/apps/{appId}/keys")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Issue a scoped Open API key (plaintext returned once)")
    public ApiResponse<Map<String, Object>> issueKey(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @PathVariable Long appId,
                                                     @Valid @RequestBody IssueKeyRequest req) {
        return ApiResponse.ok(service.issueApiKey(appId, principal.userId(), req.name(), req.scopes(), req.expiresInDays()));
    }

    @GetMapping("/apps/{appId}/keys")
    public ApiResponse<List<DeveloperApiKey>> listKeys(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long appId) {
        return ApiResponse.ok(service.listKeys(appId, principal.userId()));
    }

    @DeleteMapping("/keys/{keyId}")
    public ApiResponse<Void> revokeKey(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long keyId) {
        service.revokeKey(keyId, principal.userId());
        return ApiResponse.ok();
    }

    @GetMapping("/apps/{appId}/webhooks/deliveries")
    @Operation(summary = "List recent webhook delivery attempts for a developer app")
    public ApiResponse<List<DeveloperWebhookDelivery>> listWebhookDeliveries(@AuthenticationPrincipal AuthPrincipal principal,
                                                                             @PathVariable Long appId) {
        service.getOwnedApp(appId, principal.userId());
        return ApiResponse.ok(webhookService.listDeliveries(appId));
    }

    @PostMapping("/apps/{appId}/webhooks/test")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Send a signed test webhook event to the developer app")
    public ApiResponse<DeveloperWebhookDelivery> testWebhook(@AuthenticationPrincipal AuthPrincipal principal,
                                                             @PathVariable Long appId) {
        DeveloperApp app = service.getOwnedApp(appId, principal.userId());
        return ApiResponse.ok(webhookService.dispatchToApp(app, "ping", Map.of("message", "FuzzStar webhook test")));
    }

    public record CreateAppRequest(@NotBlank @Size(max = 120) String appName,
                                   @Size(max = 1000) String description,
                                   @Size(max = 300) String homepageUrl,
                                   @NotEmpty @Size(max = 10) List<@Size(max = 300) String> redirectUris,
                                   @Size(max = 10) List<@Size(max = 64) String> scopes,
                                   @Size(max = 32) String appType,
                                   @Size(max = 300) String webhookUrl) {}
    public record IssueKeyRequest(@NotBlank @Size(max = 80) String name,
                                  @Size(max = 10) List<@Size(max = 64) String> scopes,
                                  Integer expiresInDays) {}
}
