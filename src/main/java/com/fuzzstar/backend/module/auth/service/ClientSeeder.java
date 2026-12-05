package com.fuzzstar.backend.module.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.UUID;

/**
 * 开发辅助：首次启动时按需注册一个公共客户端（PKCE，无密钥）。
 * 需显式设置 FZ_SEED_CLIENT=true 才执行，生产环境建议直接向
 * oauth2_registered_client 表插入正式客户端。
 */
@Component
public class ClientSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(ClientSeeder.class);
    private static final String SEED_CLIENT_ID = "fuzstar-web";

    private final RegisteredClientRepository clientRepository;
    private final Environment environment;

    public ClientSeeder(RegisteredClientRepository clientRepository, Environment environment) {
        this.clientRepository = clientRepository;
        this.environment = environment;
    }

    @Override
    public void run(String... args) {
        if (!"true".equalsIgnoreCase(environment.getProperty("FZ_SEED_CLIENT"))) {
            return;
        }
        if (clientRepository.findByClientId(SEED_CLIENT_ID) != null) {
            return;
        }
        String redirect = environment.getProperty("FZ_SEED_REDIRECT", "http://localhost:5173/callback");

        RegisteredClient client = RegisteredClient.withId(UUID.randomUUID().toString())
                .clientId(SEED_CLIENT_ID)
                .clientName("星绒社区 Web 端")
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .redirectUri(redirect)
                .scope(OidcScopes.OPENID)
                .clientSettings(ClientSettings.builder()
                        .requireAuthorizationConsent(false)
                        .requireProofKey(true)
                        .build())
                .tokenSettings(TokenSettings.builder()
                        .reuseRefreshTokens(false)
                        .build())
                .build();
        clientRepository.save(client);
        log.info("已注册开发客户端 fuzstar-web，回调地址 {}", redirect);
    }
}
