package com.fuzzstar.backend.module.auth.service;

import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 开放平台客户端生命周期管理。读取走直连 oauth2_registered_client 表的 SQL
 * （包装过的 RegisteredClientRepository 看不到被停用的客户端），写入走
 * RegisteredClientRepository.save，由 SAS 负责序列化（Jackson 3 带类型信息，
 * 手写 JSON 会因缺 @class 无法被 SAS 反序列化）。
 *
 * <p>客户端类型：
 * <ul>
 *   <li>public：无密钥，授权码 + PKCE，认证方式 none，适合前端 SPA</li>
 *   <li>confidential：client_secret_basic/post，secret 仅 {bcrypt} 哈希落库，
 *       明文只在创建与重置时返回一次</li>
 * </ul>
 * 启停状态存于 client_settings 自定义键 fuzstar.enabled，
 * 由 EnabledClientRepository 在授权/令牌端点强制生效。
 */
@Service
public class ClientService {

    private static final Pattern CLIENT_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9_-]{3,49}$");
    private static final Pattern SCOPE_PATTERN = Pattern.compile("^[a-zA-Z0-9:._-]{1,64}$");
    private static final int MAX_REDIRECTS = 10;
    private static final int MAX_SCOPES = 10;
    private static final int SECRET_BYTES = 32;

    private final RegisteredClientRepository clientRepository;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final PasswordEncoder passwordEncoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
    private final SecureRandom random = new SecureRandom();

    public ClientService(RegisteredClientRepository clientRepository,
                         JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.clientRepository = clientRepository;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public record CreateCmd(String clientId, String clientName, String clientType,
                            List<String> redirectUris, List<String> scopes,
                            Boolean consentRequired, Boolean withRefreshToken) {
    }

    public record UpdateCmd(String clientName, List<String> redirectUris, List<String> scopes,
                            Boolean consentRequired, Boolean enabled) {
    }

    public record ClientView(String clientId, String clientName, String clientType,
                             List<String> grantTypes, List<String> scopes,
                             List<String> redirectUris, boolean pkceRequired,
                             boolean consentRequired, boolean enabled,
                             boolean hasSecret, String createdAt) {
    }

    public record CreatedClient(String clientSecret, ClientView client) {
    }

    /** 数据库原始行：全量字段，重建 RegisteredClient 用 */
    private record ClientRow(String id, String clientId, Timestamp issuedAt, String secret,
                             String name, String authMethods, String grants,
                             String redirectUris, String scopes,
                             String clientSettings, String tokenSettings) {
    }

    public List<ClientView> list() {
        return jdbc.query("SELECT * FROM oauth2_registered_client ORDER BY client_id_issued_at",
                (rs, i) -> mapRow(new ClientRow(rs.getString("id"), rs.getString("client_id"),
                        rs.getTimestamp("client_id_issued_at"), rs.getString("client_secret"),
                        rs.getString("client_name"),
                        rs.getString("client_authentication_methods"),
                        rs.getString("authorization_grant_types"),
                        rs.getString("redirect_uris"), rs.getString("scopes"),
                        rs.getString("client_settings"), rs.getString("token_settings"))));
    }

    public ClientView get(String clientId) {
        return mapRow(loadRow(clientId));
    }

    public CreatedClient create(CreateCmd cmd) {
        String clientId = cmd.clientId() == null || cmd.clientId().isBlank()
                ? "fz-" + randomToken(6)
                : cmd.clientId();
        if (!CLIENT_ID_PATTERN.matcher(clientId).matches()) {
            throw new BizException(ErrorCode.CLIENT_ID_INVALID);
        }
        // SAS 对已存在 client_id 抛 IllegalArgumentException 而非唯一键异常，必须预检查
        if (exists(clientId)) {
            throw new BizException(ErrorCode.CLIENT_ID_EXISTS);
        }
        boolean confidential = !"public".equalsIgnoreCase(
                cmd.clientType() == null ? "confidential" : cmd.clientType());
        List<String> redirects = validateRedirects(cmd.redirectUris());
        List<String> scopes = validateScopes(cmd.scopes());
        boolean consent = cmd.consentRequired() != null && cmd.consentRequired();

        List<String> grants = new ArrayList<>(List.of("authorization_code"));
        if (cmd.withRefreshToken() == null || cmd.withRefreshToken()) {
            grants.add("refresh_token");
        }

        String plainSecret = null;
        if (confidential) {
            plainSecret = randomToken(32);
        }

        RegisteredClient.Builder builder = RegisteredClient.withId(clientId)
                .clientId(clientId)
                .clientName(requireName(cmd.clientName()))
                .authorizationGrantTypes(g -> grants.forEach(t -> g.add(new AuthorizationGrantType(t))))
                .redirectUris(r -> redirects.forEach(r::add))
                .scopes(s -> scopes.forEach(s::add))
                .clientSettings(ClientSettings.builder()
                        .requireProofKey(!confidential)
                        .requireAuthorizationConsent(consent)
                        .setting("fuzstar.enabled", true)
                        .build())
                .tokenSettings(defaultTokenSettings());
        if (confidential) {
            builder.clientSecret(passwordEncoder.encode(plainSecret));
            builder.clientAuthenticationMethods(m -> {
                m.add(ClientAuthenticationMethod.CLIENT_SECRET_BASIC);
                m.add(ClientAuthenticationMethod.CLIENT_SECRET_POST);
            });
        } else {
            builder.clientAuthenticationMethod(ClientAuthenticationMethod.NONE);
        }

        try {
            clientRepository.save(builder.build());
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.CLIENT_ID_EXISTS);
        }
        return new CreatedClient(plainSecret, get(clientId));
    }

    public ClientView update(String clientId, UpdateCmd cmd) {
        ClientRow row = loadRow(clientId);
        Map<String, Object> settings = readSettings(row.clientSettings());

        List<String> redirects = split(row.redirectUris());
        List<String> scopes = split(row.scopes());
        List<String> newRedirects = cmd.redirectUris() != null
                ? validateRedirects(cmd.redirectUris()) : redirects;
        List<String> newScopes = cmd.scopes() != null ? validateScopes(cmd.scopes()) : scopes;
        if (cmd.consentRequired() != null) {
            settings.put("settings.client.require-authorization-consent", cmd.consentRequired());
        }
        if (cmd.enabled() != null) {
            settings.put("fuzstar.enabled", cmd.enabled());
        }

        RegisteredClient client = rebuild(row, toClientSettings(settings),
                cmd.clientName(), newRedirects, newScopes).build();
        clientRepository.save(client);
        return get(clientId);
    }

    /** 生成新密钥并落 {bcrypt} 哈希；旧密钥立即失效，明文仅本次返回 */
    public CreatedClient resetSecret(String clientId) {
        ClientRow row = loadRow(clientId);
        if (row.secret() == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "公共客户端（PKCE）没有密钥可重置");
        }
        String plainSecret = randomToken(32);
        clientRepository.save(rebuild(row, null, null, null, null)
                .clientSecret(passwordEncoder.encode(plainSecret))
                .build());
        return new CreatedClient(plainSecret, get(clientId));
    }

    public void delete(String clientId) {
        requireExists(clientId);
        jdbc.update("DELETE FROM oauth2_registered_client WHERE client_id = ?", clientId);
    }

    // ---------- 内部结构 ----------

    /** 重建客户端。name/redirects/scopes 传 null 表示沿用库中值；
     *  Builder 的集合方法是追加语义，覆盖值必须在这里一次到位，不能链式叠加 */
    private RegisteredClient.Builder rebuild(ClientRow row, ClientSettings settingsOverride,
                                             String name, List<String> redirects, List<String> scopes) {
        RegisteredClient.Builder builder = RegisteredClient.withId(row.id())
                .clientId(row.clientId)
                .clientIdIssuedAt(row.issuedAt() == null ? null : row.issuedAt().toInstant())
                .clientName(name != null && !name.isBlank() ? name : row.name())
                .clientAuthenticationMethods(m -> split(row.authMethods())
                        .forEach(a -> m.add(new ClientAuthenticationMethod(a))))
                .authorizationGrantTypes(g -> split(row.grants())
                        .forEach(t -> g.add(new AuthorizationGrantType(t))))
                .redirectUris(r -> (redirects != null ? redirects : split(row.redirectUris()))
                        .forEach(r::add))
                .scopes(s -> (scopes != null ? scopes : split(row.scopes())).forEach(s::add));
        if (row.secret() != null) {
            builder.clientSecret(row.secret());
        }
        builder.clientSettings(settingsOverride != null
                ? settingsOverride : toClientSettings(readSettings(row.clientSettings())));
        // token 设置不读库回灌：settings 键必须齐全，否则 SAS getter 断言失败；
        // 本服务的 token TTL 对所有客户端一致，固定默认重建语义等价
        builder.tokenSettings(defaultTokenSettings());
        return builder;
    }

    /** 完整 token 设置：SAS 7.2 的 builder 无内置默认值，缺键会在发令牌时断言失败 */
    private TokenSettings defaultTokenSettings() {
        return TokenSettings.builder()
                .authorizationCodeTimeToLive(Duration.ofMinutes(5))
                .accessTokenTimeToLive(Duration.ofMinutes(5))
                .accessTokenFormat(OAuth2TokenFormat.SELF_CONTAINED)
                .refreshTokenTimeToLive(Duration.ofMinutes(60))
                .deviceCodeTimeToLive(Duration.ofMinutes(10))
                .reuseRefreshTokens(false)
                .idTokenSignatureAlgorithm(SignatureAlgorithm.RS256)
                .x509CertificateBoundAccessTokens(false)
                .build();
    }

    private ClientSettings toClientSettings(Map<String, Object> settings) {
        return ClientSettings.withSettings(new LinkedHashMap<>(settings)).build();
    }

    private ClientView mapRow(ClientRow row) {
        Map<String, Object> settings = readSettings(row.clientSettings());
        boolean pkce = Boolean.TRUE.equals(settings.get("settings.client.require-proof-key"));
        boolean consent = Boolean.TRUE.equals(settings.get("settings.client.require-authorization-consent"));
        boolean enabled = !Boolean.FALSE.equals(settings.get("fuzstar.enabled"));
        boolean confidential = row.authMethods() != null && row.authMethods().contains("client_secret");
        return new ClientView(row.clientId(), row.name(), confidential ? "confidential" : "public",
                split(row.grants()), split(row.scopes()), split(row.redirectUris()),
                pkce, consent, enabled, confidential,
                row.issuedAt() == null ? null : row.issuedAt().toLocalDateTime().toString());
    }

    private ClientRow loadRow(String clientId) {
        List<ClientRow> rows = jdbc.query(
                "SELECT * FROM oauth2_registered_client WHERE client_id = ?",
                (rs, i) -> new ClientRow(rs.getString("id"), rs.getString("client_id"),
                        rs.getTimestamp("client_id_issued_at"), rs.getString("client_secret"),
                        rs.getString("client_name"),
                        rs.getString("client_authentication_methods"),
                        rs.getString("authorization_grant_types"),
                        rs.getString("redirect_uris"), rs.getString("scopes"),
                        rs.getString("client_settings"), rs.getString("token_settings")),
                clientId);
        if (rows.isEmpty()) {
            throw new BizException(ErrorCode.CLIENT_NOT_FOUND);
        }
        return rows.get(0);
    }

    private void requireExists(String clientId) {
        if (!exists(clientId)) {
            throw new BizException(ErrorCode.CLIENT_NOT_FOUND);
        }
    }

    private boolean exists(String clientId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM oauth2_registered_client WHERE client_id = ?",
                Integer.class, clientId);
        return count != null && count > 0;
    }

    private List<String> validateRedirects(List<String> uris) {
        if (uris == null || uris.isEmpty() || uris.size() > MAX_REDIRECTS) {
            throw new BizException(ErrorCode.PARAM_INVALID, "回调地址 1-10 个");
        }
        for (String uri : uris) {
            try {
                URI parsed = URI.create(uri.trim());
                if (!("http".equals(parsed.getScheme()) || "https".equals(parsed.getScheme()))
                        || parsed.getHost() == null) {
                    throw new IllegalArgumentException();
                }
            } catch (RuntimeException e) {
                throw new BizException(ErrorCode.CLIENT_REDIRECT_INVALID, uri);
            }
        }
        return uris.stream().map(String::trim).distinct().toList();
    }

    private List<String> validateScopes(List<String> scopes) {
        if (scopes == null || scopes.isEmpty() || scopes.size() > MAX_SCOPES) {
            throw new BizException(ErrorCode.CLIENT_SCOPE_INVALID);
        }
        for (String scope : scopes) {
            if (!SCOPE_PATTERN.matcher(scope).matches()) {
                throw new BizException(ErrorCode.CLIENT_SCOPE_INVALID, scope);
            }
        }
        return scopes.stream().distinct().toList();
    }

    private String requireName(String name) {
        if (name == null || name.isBlank() || name.length() > 200) {
            throw new BizException(ErrorCode.PARAM_INVALID, "客户端名称不能为空且不超过 200 字");
        }
        return name;
    }

    private String randomToken(int bytes) {
        byte[] buf = new byte[bytes];
        random.nextBytes(buf);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }

    /** 读取 settings JSON；剔除 SAS 序列化写入的 @class 类型键 */
    private Map<String, Object> readSettings(String json) {
        Map<String, Object> map = json == null || json.isBlank()
                ? new LinkedHashMap<>()
                : objectMapper.readValue(json, new TypeReference<>() {
                });
        map.remove("@class");
        return map;
    }

    private List<String> split(String value) {
        return value == null || value.isBlank() ? List.of() : List.of(value.split(","));
    }
}
