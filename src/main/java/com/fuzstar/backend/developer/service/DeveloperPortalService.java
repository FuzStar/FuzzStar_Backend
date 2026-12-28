package com.fuzstar.backend.developer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.developer.mapper.DeveloperApiKeyMapper;
import com.fuzstar.backend.developer.mapper.DeveloperAppMapper;
import com.fuzstar.backend.developer.model.DeveloperApiKey;
import com.fuzstar.backend.developer.model.DeveloperApp;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.ops.metrics.FuzzStarMetrics;
import com.fuzstar.backend.ops.service.OpsWebhookService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;

@Service
public class DeveloperPortalService {

    private final DeveloperAppMapper appMapper;
    private final DeveloperApiKeyMapper apiKeyMapper;
    private final RegisteredClientRepository clientRepository;
    private final PasswordEncoder passwordEncoder;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    @Autowired(required = false)
    private FuzzStarMetrics metrics;
    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    public DeveloperPortalService(DeveloperAppMapper appMapper,
                                  DeveloperApiKeyMapper apiKeyMapper,
                                  RegisteredClientRepository clientRepository,
                                  PasswordEncoder passwordEncoder,
                                  DynamicConfigService configService,
                                  AuditLogService auditLogService) {
        this.appMapper = appMapper;
        this.apiKeyMapper = apiKeyMapper;
        this.clientRepository = clientRepository;
        this.passwordEncoder = passwordEncoder;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public Map<String, Object> createApp(Long ownerUserId, String appName, String description,
                                         String homepageUrl, List<String> redirectUris,
                                         List<String> requestedScopes, String appType,
                                         String webhookUrl) {
        if (!configService.getBoolean("developer.portal.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Developer portal is currently disabled");
        }
        int maxApps = Math.max(1, configService.getInt("developer.max_apps_per_user"));
        Long currentCount = appMapper.selectCount(new LambdaQueryWrapper<DeveloperApp>()
                .eq(DeveloperApp::getOwnerUserId, ownerUserId)
                .eq(DeveloperApp::getStatus, "ACTIVE"));
        if (currentCount != null && currentCount >= maxApps) {
            throw new BusinessException(ErrorCode.CONFLICT, "Maximum active developer apps reached (" + maxApps + ")");
        }
        if (redirectUris == null || redirectUris.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "At least one exact redirectUri is required");
        }
        for (String uri : redirectUris) {
            validateExactRedirectUri(uri);
        }
        if (webhookUrl != null && !webhookUrl.isBlank()) {
            OpsWebhookService.validateSafeUrl(webhookUrl);
        }
        Set<String> allowedScopes = new HashSet<>(configService.getCsvList("developer.allowed_oauth_scopes"));
        List<String> scopes = (requestedScopes == null || requestedScopes.isEmpty())
                ? List.of("openid", "profile")
                : requestedScopes.stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        for (String s : scopes) {
            if (!allowedScopes.contains(s)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Disallowed OAuth2 scope: " + s);
            }
        }

        boolean confidential = "CONFIDENTIAL_SERVER".equalsIgnoreCase(appType);
        String clientId = "fs_app_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        String rawSecret = confidential ? HashUtils.randomToken(32) : null;

        RegisteredClient.Builder builder = RegisteredClient.withId(UUID.randomUUID().toString())
                .clientId(clientId)
                .clientName(appName.trim())
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .clientAuthenticationMethod(confidential
                        ? ClientAuthenticationMethod.CLIENT_SECRET_BASIC
                        : ClientAuthenticationMethod.NONE)
                .clientSettings(ClientSettings.builder()
                        .requireProofKey(true) // Enforce OAuth 2.1 PKCE
                        .requireAuthorizationConsent(true)
                        .build())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(Duration.ofMinutes(15))
                        .refreshTokenTimeToLive(Duration.ofDays(14))
                        .reuseRefreshTokens(false)
                        .build());
        if (confidential) {
            builder.clientSecret(passwordEncoder.encode(rawSecret));
        }
        redirectUris.forEach(u -> builder.redirectUri(u.trim()));
        scopes.forEach(builder::scope);
        clientRepository.save(builder.build());

        OffsetDateTime now = OffsetDateTime.now();
        DeveloperApp app = new DeveloperApp();
        app.setOwnerUserId(ownerUserId);
        app.setAppName(appName.trim());
        app.setDescription(description == null ? "" : description.trim());
        app.setHomepageUrl(homepageUrl == null ? "" : homepageUrl.trim());
        app.setOauthClientId(clientId);
        app.setRedirectUris(redirectUris.stream().map(String::trim).toList());
        app.setScopes(scopes);
        app.setAppType(confidential ? "CONFIDENTIAL_SERVER" : "PUBLIC_SPA");
        app.setStatus("ACTIVE");
        app.setWebhookUrl(webhookUrl == null ? "" : webhookUrl.trim());
        app.setWebhookSecret(webhookUrl != null && !webhookUrl.isBlank() ? HashUtils.randomToken(24) : "");
        app.setCreatedAt(now);
        app.setUpdatedAt(now);
        appMapper.insert(app);

        if (metrics != null) metrics.incrementDevAppsCreated();
        if (auditLogService != null) {
            auditLogService.record(ownerUserId, "DEV_APP_CREATED", "DEVELOPER_APP", String.valueOf(app.getId()),
                    Map.of("clientId", clientId, "appType", app.getAppType()));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("app", app);
        result.put("oauthClientId", clientId);
        result.put("requireProofKey", true);
        if (rawSecret != null) {
            result.put("oauthClientSecretOnce", rawSecret);
        }
        if (app.getWebhookSecret() != null && !app.getWebhookSecret().isBlank()) {
            result.put("webhookSecretOnce", app.getWebhookSecret());
        }
        return result;
    }

    public List<DeveloperApp> listMyApps(Long ownerUserId) {
        return appMapper.selectList(new LambdaQueryWrapper<DeveloperApp>()
                .eq(DeveloperApp::getOwnerUserId, ownerUserId)
                .orderByDesc(DeveloperApp::getCreatedAt));
    }

    @Transactional
    public void revokeApp(Long appId, Long ownerUserId) {
        DeveloperApp app = requireOwnedApp(appId, ownerUserId);
        app.setStatus("REVOKED");
        app.setUpdatedAt(OffsetDateTime.now());
        appMapper.updateById(app);
        List<DeveloperApiKey> keys = apiKeyMapper.selectList(new LambdaQueryWrapper<DeveloperApiKey>()
                .eq(DeveloperApiKey::getAppId, appId)
                .eq(DeveloperApiKey::getRevoked, false));
        for (DeveloperApiKey k : keys) {
            k.setRevoked(true);
            apiKeyMapper.updateById(k);
        }
        if (jdbcTemplate != null && app.getOauthClientId() != null && !app.getOauthClientId().isBlank()) {
            jdbcTemplate.update("DELETE FROM oauth2_registered_client WHERE client_id = ?", app.getOauthClientId());
        }
    }

    @Transactional
    public Map<String, Object> issueApiKey(Long appId, Long ownerUserId, String name,
                                           List<String> requestedScopes, Integer expiresInDays) {
        DeveloperApp app = requireOwnedApp(appId, ownerUserId);
        if (!"ACTIVE".equals(app.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Developer app is not active");
        }
        int maxKeys = Math.max(1, configService.getInt("developer.max_keys_per_app"));
        Long count = apiKeyMapper.selectCount(new LambdaQueryWrapper<DeveloperApiKey>()
                .eq(DeveloperApiKey::getAppId, appId)
                .eq(DeveloperApiKey::getRevoked, false));
        if (count != null && count >= maxKeys) {
            throw new BusinessException(ErrorCode.CONFLICT, "Maximum active API keys reached (" + maxKeys + ")");
        }
        Set<String> allowed = new HashSet<>(configService.getCsvList("developer.allowed_api_scopes"));
        List<String> scopes = (requestedScopes == null || requestedScopes.isEmpty())
                ? List.of("read:artworks", "read:fursonas")
                : requestedScopes.stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        for (String s : scopes) {
            if (!allowed.contains(s)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Disallowed API key scope: " + s);
            }
        }
        String rawKey = "fs_live_" + HashUtils.randomToken(32);
        String prefix = rawKey.substring(0, 14);
        String hash = HashUtils.sha256Hex(rawKey);
        OffsetDateTime now = OffsetDateTime.now();

        DeveloperApiKey row = new DeveloperApiKey();
        row.setAppId(appId);
        row.setOwnerUserId(ownerUserId);
        row.setKeyPrefix(prefix);
        row.setKeyHash(hash);
        row.setName(name.trim());
        row.setScopes(scopes);
        row.setRateLimitPerMin(60);
        row.setExpiresAt(expiresInDays != null && expiresInDays > 0 ? now.plusDays(expiresInDays) : null);
        row.setRevoked(false);
        row.setCreatedAt(now);
        apiKeyMapper.insert(row);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("keyId", row.getId());
        out.put("keyPrefix", prefix);
        out.put("apiKeyOnce", rawKey);
        out.put("scopes", scopes);
        return out;
    }

    public List<DeveloperApiKey> listKeys(Long appId, Long ownerUserId) {
        requireOwnedApp(appId, ownerUserId);
        return apiKeyMapper.selectList(new LambdaQueryWrapper<DeveloperApiKey>()
                .eq(DeveloperApiKey::getAppId, appId)
                .orderByDesc(DeveloperApiKey::getCreatedAt));
    }

    @Transactional
    public void revokeKey(Long keyId, Long ownerUserId) {
        DeveloperApiKey row = apiKeyMapper.selectById(keyId);
        if (row == null || !row.getOwnerUserId().equals(ownerUserId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "API key not found");
        }
        row.setRevoked(true);
        apiKeyMapper.updateById(row);
    }

    public DeveloperApiKey authenticateApiKey(String rawKey, String requiredScope) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Missing X-API-Key header");
        }
        String hash = HashUtils.sha256Hex(rawKey.trim());
        DeveloperApiKey key = apiKeyMapper.selectOne(new LambdaQueryWrapper<DeveloperApiKey>()
                .eq(DeveloperApiKey::getKeyHash, hash)
                .last("LIMIT 1"));
        if (key == null || Boolean.TRUE.equals(key.getRevoked())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Invalid or revoked API key");
        }
        if (key.getExpiresAt() != null && key.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "API key expired");
        }
        DeveloperApp app = appMapper.selectById(key.getAppId());
        if (app == null || !"ACTIVE".equals(app.getStatus())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Developer app is not active");
        }
        if (requiredScope != null && !requiredScope.isBlank()) {
            List<String> scopes = key.getScopes() == null ? List.of() : key.getScopes();
            if (!scopes.contains(requiredScope)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "API key missing required scope: " + requiredScope);
            }
        }
        key.setLastUsedAt(OffsetDateTime.now());
        apiKeyMapper.updateById(key);
        if (metrics != null) metrics.incrementOpenApiRequests();
        return key;
    }

    public DeveloperApp getOwnedApp(Long appId, Long ownerUserId) {
        return requireOwnedApp(appId, ownerUserId);
    }

    private DeveloperApp requireOwnedApp(Long appId, Long ownerUserId) {
        DeveloperApp app = appMapper.selectById(appId);
        if (app == null || !app.getOwnerUserId().equals(ownerUserId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Developer app not found");
        }
        return app;
    }

    private void validateExactRedirectUri(String raw) {
        if (raw == null || raw.isBlank() || raw.contains("*")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Wildcard or blank redirectUri is forbidden");
        }
        URI uri;
        try {
            uri = URI.create(raw.trim());
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Malformed redirectUri: " + raw);
        }
        String scheme = uri.getScheme();
        if ("https".equalsIgnoreCase(scheme)) {
            return;
        }
        if ("http".equalsIgnoreCase(scheme)) {
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if ("localhost".equals(host) || "127.0.0.1".equals(host)) {
                return;
            }
        }
        throw new BusinessException(ErrorCode.VALIDATION_FAILED, "OAuth2 redirectUri must use HTTPS (or http://localhost for dev)");
    }
}
