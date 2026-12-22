package com.fuzstar.backend;

import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Full Spring Boot 4.2.0 + Spring Security 7.0 + Flyway V1-V7 + PostgreSQL 17 + Redis 7 integration test.
 * Enabled in GitHub Actions via CI_INTEGRATION=true.
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "CI_INTEGRATION", matches = "true")
class FuzzStarCiIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private DynamicConfigService configService;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private RegisteredClientRepository registeredClientRepository;

    @Autowired
    private ProxyManager<String> rateLimitProxyManager;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    @Test
    void oidcDiscoveryAndJwksShouldWork() throws Exception {
        mockMvc.perform(get("/.well-known/openid-configuration"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issuer").exists())
                .andExpect(jsonPath("$.jwks_uri").exists());

        mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys").isArray());
    }

    @Test
    void publicDynamicConfigsDisclaimersAndOpenApiShouldWork() throws Exception {
        mockMvc.perform(get("/api/v1/configs/public"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(get("/api/v1/account/deletion/disclaimer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").exists())
                .andExpect(jsonPath("$.data.coolingOffDays").isNumber());

        mockMvc.perform(get("/api/v1/penalties/pledge-template"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").exists());

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists());
    }

    @Test
    void crossTldDynamicCorsPreflightShouldAllowConfiguredOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/configs/public")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
    }

    @Test
    void dynamicConfigUpdateShouldEvictRedisAndWriteAuditLog() {
        String key = "moderation.max_tags_per_item";
        String original = configService.getString(key);
        configService.updateConfig(key, "15", 0L);
        assertThat(configService.getInt(key)).isEqualTo(15);

        assertThat(auditLogService.listRecent("CONFIG_UPDATED", 10))
                .anyMatch(l -> key.equals(l.getTargetId()));

        configService.updateConfig(key, original, 0L);
    }

    @Test
    void oauth2RegisteredClientShouldPersistInPostgresWithPkce() {
        String clientId = "ci-test-spa-" + UUID.randomUUID().toString().substring(0, 8);
        RegisteredClient client = RegisteredClient.withId(UUID.randomUUID().toString())
                .clientId(clientId)
                .clientName("CI Test SPA")
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("https://app.fuzzstar.example/cb")
                .scope("openid")
                .clientSettings(ClientSettings.builder().requireProofKey(true).build())
                .build();
        registeredClientRepository.save(client);

        RegisteredClient loaded = registeredClientRepository.findByClientId(clientId);
        assertThat(loaded).isNotNull();
        assertThat(loaded.getClientSettings().isRequireProofKey()).isTrue();
    }

    @Test
    void distributedRedisRateLimiterShouldConsumeAndThrottle() {
        String bucketKey = "fs:ci:rl:" + UUID.randomUUID();
        BucketConfiguration cfg = BucketConfiguration.builder()
                .addLimit(Bandwidth.builder().capacity(2).refillGreedy(2, Duration.ofMinutes(1)).build())
                .build();
        Bucket bucket = rateLimitProxyManager.builder().build(bucketKey, () -> cfg);
        assertThat(bucket.tryConsume(1)).isTrue();
        assertThat(bucket.tryConsume(1)).isTrue();
        assertThat(bucket.tryConsume(1)).isFalse();
    }
}
