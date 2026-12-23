package com.fuzstar.backend;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.web.SecurityHeadersFilter;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserNotificationPreference;
import com.fuzstar.backend.identity.service.NotificationPreferenceService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.RefreshTokenService;
import com.fuzstar.backend.security.mfa.MfaService;
import com.fuzstar.backend.security.mfa.RecoveryCodeService;
import com.fuzstar.backend.security.mfa.TotpUtil;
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
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private MfaService mfaService;

    @Autowired
    private RecoveryCodeService recoveryCodeService;

    @Autowired
    private NotificationPreferenceService notificationPreferenceService;

    @Autowired
    private org.springframework.data.redis.core.StringRedisTemplate stringRedisTemplate;

    @Autowired
    private SecurityHeadersFilter securityHeadersFilter;

    @Autowired
    private com.fuzstar.backend.security.webauthn.WebAuthnService webAuthnService;

    @Autowired
    private org.springframework.data.redis.core.StringRedisTemplate redisForWebAuthn;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .addFilters(securityHeadersFilter)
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
        configService.updateConfig(key, "15", null);
        assertThat(configService.getInt(key)).isEqualTo(15);

        assertThat(auditLogService.listRecent("CONFIG_UPDATED", 10))
                .anyMatch(l -> key.equals(l.getTargetId()));

        configService.updateConfig(key, original, null);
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

    @Test
    void extendedUserProfileFieldsAndV8ConfigsShouldPersistInPostgres() {
        assertThat(configService.getCsvList("identity.allowed_creator_roles"))
                .contains("FURRY", "FURSUITER", "ARTIST", "PHOTOGRAPHER", "FURSUIT_MAKER");
        assertThat(configService.getInt("identity.max_interest_tags")).isGreaterThan(0);

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername("ci_fox_" + suffix);
        u.setNickname("CI Fox");
        u.setEmail("ci_fox_" + suffix + "@example.com");
        u.setEmailVerified(true);
        u.setBio("bio");
        u.setPronouns("he/him");
        u.setRegion("Shanghai");
        u.setCreatorRoles(List.of("FURSUITER", "PHOTOGRAPHER"));
        u.setInterestTags(List.of("fox", "conventions"));
        u.setBirthday(LocalDate.of(2000, 1, 2));
        u.setShowBirthday(true);
        u.setExternalLinks("[]");
        u.setStatus("ACTIVE");
        u.setSecurityVersion(1);
        u.setRole("USER");
        OffsetDateTime now = OffsetDateTime.now();
        u.setLastLoginAt(now);
        u.setCreatedAt(now);
        u.setUpdatedAt(now);
        userMapper.insert(u);

        User loaded = userMapper.selectById(u.getId());
        assertThat(loaded).isNotNull();
        assertThat(loaded.getPronouns()).isEqualTo("he/him");
        assertThat(loaded.getRegion()).isEqualTo("Shanghai");
        assertThat(loaded.getCreatorRoles()).containsExactlyInAnyOrder("FURSUITER", "PHOTOGRAPHER");
        assertThat(loaded.getInterestTags()).containsExactlyInAnyOrder("fox", "conventions");
        assertThat(loaded.getBirthday()).isEqualTo(LocalDate.of(2000, 1, 2));
        assertThat(loaded.getShowBirthday()).isTrue();
        assertThat(loaded.getLastLoginAt()).isNotNull();
    }

    @Test
    void v9SearchPromptsAndDynamicSpiConfigsShouldWork() throws Exception {
        assertThat(configService.getString("search.provider")).isEqualTo("POSTGRES");
        assertThat(configService.getString("feed.ranking.strategy")).isEqualTo("CHRONOLOGICAL");
        assertThat(configService.getString("moderation.image_safety.provider")).isEqualTo("LOCAL_ONLY");
        assertThat(configService.getString("identity.sms.provider")).isEqualTo("DISABLED");

        mockMvc.perform(get("/api/v1/search?q=fox"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.provider").value("POSTGRES"));

        mockMvc.perform(get("/api/v1/prompts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void v10AuditHashChainShouldVerifyIntactOnPostgresJsonb() {
        auditLogService.record(null, "CI_CHAIN_TEST_1", "TEST", "1",
                Map.of("zeta", 1, "alpha", "hello", "nested", Map.of("b", 2, "a", 1)));
        auditLogService.record(null, "CI_CHAIN_TEST_2", "TEST", "2",
                Map.of("step", 2, "ok", true));

        Map<String, Object> verify = auditLogService.verifyChain();
        assertThat(verify.get("valid")).isEqualTo(true);
        assertThat(((Number) verify.get("checked")).longValue()).isGreaterThanOrEqualTo(2L);
        assertThat(verify.get("firstBrokenId")).isNull();
    }

    @Test
    void refreshTokenAtomicLuaRotationAndSessionDetailsShouldWorkOnRedis() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername("ci_rt_" + suffix);
        u.setNickname("CI RT User");
        u.setEmail("ci_rt_" + suffix + "@example.com");
        u.setEmailVerified(true);
        u.setBio("");
        u.setPronouns("");
        u.setRegion("");
        u.setCreatorRoles(List.of());
        u.setInterestTags(List.of());
        u.setShowBirthday(false);
        u.setExternalLinks("[]");
        u.setStatus("ACTIVE");
        u.setSecurityVersion(1);
        u.setRole("USER");
        OffsetDateTime now = OffsetDateTime.now();
        u.setLastLoginAt(now);
        u.setCreatedAt(now);
        u.setUpdatedAt(now);
        userMapper.insert(u);
        Long userId = u.getId();

        refreshTokenService.revokeAllForUser(userId);
        RefreshTokenService.IssuedRefreshToken issued =
                refreshTokenService.issueNewFamily(userId, "dev-hash-1", "CI-Browser/1.0");

        List<Map<String, String>> sessions = refreshTokenService.listSessionDetails(userId);
        assertThat(sessions).anyMatch(s ->
                issued.familyId().equals(s.get("familyId"))
                        && "CI-Browser/1.0".equals(s.get("deviceLabel")));

        RefreshTokenService.RotationResult rotated =
                refreshTokenService.rotate(issued.token(), "dev-hash-1");
        assertThat(rotated.userId()).isEqualTo(userId);
        assertThat(rotated.refreshToken().familyId()).isEqualTo(issued.familyId());

        assertThatThrownBy(() -> refreshTokenService.rotate(issued.token(), "dev-hash-1"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_REUSE_DETECTED);

        assertThat(refreshTokenService.listActiveFamilies(userId)).isEmpty();
    }

    @Test
    void v11CultureTaxonomyBadgesAndAnnouncementsShouldWork() throws Exception {
        assertThat(configService.getInt("auth.recovery_code.length")).isEqualTo(25);
        assertThat(configService.getBoolean("feature.creator_directory.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.badges.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.announcements.enabled")).isTrue();

        mockMvc.perform(get("/api/v1/creators")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/taxonomy/species")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/badges")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/announcements")).andExpect(status().isOk());
    }

    @Test
    void v11TotpRecoveryCodesAndNotificationPreferencesShouldPersistInPostgres() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername("ci_mfa_" + suffix);
        u.setNickname("CI MFA User");
        u.setEmail("ci_mfa_" + suffix + "@example.com");
        u.setEmailVerified(true);
        u.setBio("");
        u.setPronouns("");
        u.setRegion("");
        u.setCreatorRoles(List.of("ARTIST"));
        u.setCreatorStatusBadge("SHOWCASE_ONLY");
        u.setCreatorDirectoryListed(true);
        u.setInterestTags(List.of());
        u.setShowBirthday(false);
        u.setExternalLinks("[]");
        u.setStatus("ACTIVE");
        u.setSecurityVersion(1);
        u.setRole("USER");
        OffsetDateTime now = OffsetDateTime.now();
        u.setLastLoginAt(now);
        u.setCreatedAt(now);
        u.setUpdatedAt(now);
        userMapper.insert(u);
        Long userId = u.getId();

        // TOTP setup & enable + 25-char emergency recovery codes
        Map<String, Object> setup = mfaService.setupTotp(userId, u.getUsername());
        String secret = String.valueOf(setup.get("secretBase32"));
        String code = TotpUtil.generateCode(secret, java.time.Instant.now().getEpochSecond());
        Map<String, Object> enabled = mfaService.enableTotp(userId, code);
        assertThat(enabled.get("enabled")).isEqualTo(true);

        @SuppressWarnings("unchecked")
        List<String> recoveryCodes = (List<String>) enabled.get("recoveryCodes");
        assertThat(recoveryCodes).isNotEmpty();
        assertThat(RecoveryCodeService.normalize(recoveryCodes.get(0))).hasSize(25);
        assertThat(recoveryCodeService.verifyAndConsume(userId, recoveryCodes.get(0))).isTrue();
        assertThat(recoveryCodeService.verifyAndConsume(userId, recoveryCodes.get(0))).isFalse();

        // Customizable notification preferences
        UserNotificationPreference update = new UserNotificationPreference();
        update.setNotifyNewDeviceLogin(false);
        update.setEmailEnabled(false);
        notificationPreferenceService.update(userId, update);
        assertThat(notificationPreferenceService.shouldDeliverInApp(userId, "NEW_DEVICE_LOGIN")).isFalse();
        assertThat(notificationPreferenceService.shouldDeliverEmail(userId, "NEW_DEVICE_LOGIN")).isFalse();
        assertThat(notificationPreferenceService.shouldDeliverInApp(userId, "PENALTY")).isTrue();
    }

    @Test
    void v12PersistentSessionSurvivesRedisFlushOnPostgres() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername("ci_ps_" + suffix);
        u.setNickname("CI Persistent User");
        u.setEmail("ci_ps_" + suffix + "@example.com");
        u.setEmailVerified(true);
        u.setBio("");
        u.setPronouns("");
        u.setRegion("");
        u.setCreatorRoles(List.of());
        u.setInterestTags(List.of());
        u.setShowBirthday(false);
        u.setExternalLinks("[]");
        u.setStatus("ACTIVE");
        u.setSecurityVersion(1);
        u.setRole("USER");
        OffsetDateTime now = OffsetDateTime.now();
        u.setLastLoginAt(now);
        u.setCreatedAt(now);
        u.setUpdatedAt(now);
        userMapper.insert(u);

        RefreshTokenService.IssuedRefreshToken issued =
                refreshTokenService.issueNewFamily(u.getId(), "dev-ps-1", "CI-Persist/1.0");
        // Simulate Redis restart / flush for this token & family
        stringRedisTemplate.getConnectionFactory().getConnection().serverCommands().flushDb();

        assertThat(refreshTokenService.listActiveFamilies(u.getId())).contains(issued.familyId());
        RefreshTokenService.RotationResult rotated =
                refreshTokenService.rotate(issued.token(), "dev-ps-1");
        assertThat(rotated.userId()).isEqualTo(u.getId());
        assertThat(rotated.refreshToken().familyId()).isEqualTo(issued.familyId());

        assertThatThrownBy(() -> refreshTokenService.rotate(issued.token(), "dev-ps-1"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_REUSE_DETECTED);
    }

    @Test
    void v12SecurityHeadersRssGuidelinesAndConfigsShouldWork() throws Exception {
        assertThat(configService.getBoolean("auth.lockout.enabled")).isTrue();
        assertThat(configService.getBoolean("security.idempotency.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.rss.enabled")).isTrue();

        mockMvc.perform(get("/api/v1/rss/artworks"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Robots-Tag", "noai, noimageai"));

        mockMvc.perform(get("/api/v1/guidelines/current"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void v13BootstrapSchedulesAndConfigsShouldWork() throws Exception {
        assertThat(configService.getBoolean("feature.passkey.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.content_appeal.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.batch_import.enabled")).isTrue();
        assertThat(configService.getString("auth.refresh.on_device_change")).isEqualTo("LOG_ONLY");

        mockMvc.perform(get("/api/v1/bootstrap"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configs").exists());
    }

    @Test
    void v13PasskeyRegistrationAndLoginShouldPersistInPostgres() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername("ci_pk_" + suffix);
        u.setNickname("CI Passkey User");
        u.setEmail("ci_pk_" + suffix + "@example.com");
        u.setEmailVerified(true);
        u.setBio("");
        u.setPronouns("");
        u.setRegion("");
        u.setCreatorRoles(List.of());
        u.setInterestTags(List.of());
        u.setShowBirthday(false);
        u.setExternalLinks("[]");
        u.setStatus("ACTIVE");
        u.setSecurityVersion(1);
        u.setRole("USER");
        OffsetDateTime now = OffsetDateTime.now();
        u.setLastLoginAt(now);
        u.setCreatedAt(now);
        u.setUpdatedAt(now);
        userMapper.insert(u);

        java.security.KeyPairGenerator kpg = java.security.KeyPairGenerator.getInstance("EC");
        kpg.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
        java.security.KeyPair kp = kpg.generateKeyPair();
        String spki = java.util.Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());

        Map<String, Object> regOpts = webAuthnService.createRegistrationOptions(u.getId(), u.getUsername());
        String regChal = String.valueOf(regOpts.get("challenge"));
        String credId = "ci-cred-" + suffix;
        webAuthnService.verifyAndStoreRegistration(u.getId(), regChal, credId, spki, "ES256", "CI-Key");

        Map<String, Object> loginOpts = webAuthnService.createLoginOptions(u.getUsername());
        String loginChal = String.valueOf(loginOpts.get("challenge"));
        byte[] clientData = ("{\"type\":\"webauthn.get\",\"challenge\":\"" + loginChal
                + "\",\"origin\":\"http://localhost:3000\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] authData = new byte[37];
        System.arraycopy(java.security.MessageDigest.getInstance("SHA-256").digest(
                "localhost".getBytes(java.nio.charset.StandardCharsets.UTF_8)), 0, authData, 0, 32);
        authData[32] = 0x01;
        authData[36] = 1;
        byte[] clientHash = java.security.MessageDigest.getInstance("SHA-256").digest(clientData);
        byte[] payload = new byte[authData.length + clientHash.length];
        System.arraycopy(authData, 0, payload, 0, authData.length);
        System.arraycopy(clientHash, 0, payload, authData.length, clientHash.length);
        java.security.Signature signer = java.security.Signature.getInstance("SHA256withECDSA");
        signer.initSign(kp.getPrivate());
        signer.update(payload);
        String sigB64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign());
        String cdB64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(clientData);
        String adB64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(authData);

        var pair = webAuthnService.verifyLoginAssertion(credId, cdB64, adB64, sigB64, "CI-Passkey-Agent");
        assertThat(pair.userId()).isEqualTo(u.getId());
        assertThat(pair.accessToken()).isNotBlank();
    }

    @Test
    void v14SecurityAndComplianceSuiteShouldWorkOnPostgresAndRedis() throws Exception {
        assertThat(configService.getBoolean("security.readonly_mode.enabled")).isFalse();
        assertThat(configService.getBoolean("security.step_up.enabled")).isTrue();
        assertThat(configService.getBoolean("compliance.copyright.enabled")).isTrue();
        assertThat(configService.getInt("compliance.minor.min_age_years")).isEqualTo(14);
        assertThat(configService.getBoolean("compliance.robots.disallow_ai_bots")).isTrue();

        mockMvc.perform(get("/robots.txt"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("GPTBot")));

        mockMvc.perform(get("/api/v1/compliance/legal/active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").isArray());

        mockMvc.perform(get("/api/v1/compliance/transparency-report"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.auditChainValid").value(true));
    }

    @Test
    void v15CommunityCultureCurationAndInteractionsShouldWorkOnPostgres() throws Exception {
        assertThat(configService.getBoolean("feature.fursona_relationships.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.gift_art.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.guestbook.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.curated_collections.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.social_cards.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.polls.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.sse_notifications.enabled")).isTrue();

        mockMvc.perform(get("/api/v1/engagement/culture/makers")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/engagement/curation/collections")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/engagement/curation/social-cards")).andExpect(status().isOk());
    }

    @Test
    void v16EcosystemProvenanceI18nAndOpenApiShouldWorkOnPostgres() throws Exception {
        assertThat(configService.getBoolean("feature.clubs.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.art_exchange.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.provenance.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.i18n_translations.enabled")).isTrue();
        assertThat(configService.getCsvList("i18n.supported_locales")).contains("zh-CN", "en-US");

        mockMvc.perform(get("/api/v1/ecosystem/clubs")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/ecosystem/clubs/art-exchange/events")).andExpect(status().isOk());
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
    }

    @Test
    void v17DeveloperPortalOpenApiOEmbedAndConfigsShouldWorkOnPostgres() throws Exception {
        assertThat(configService.getBoolean("developer.portal.enabled")).isTrue();
        assertThat(configService.getBoolean("media.orphan_gc.enabled")).isTrue();
        assertThat(configService.getBoolean("media.clip.enabled")).isTrue();
        assertThat(configService.getBoolean("share.oembed.enabled")).isTrue();

        mockMvc.perform(get("/api/v1/developer/oauth2/guide"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pkceRequired").value(true));

        mockMvc.perform(get("/api/open/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("UP"));

        mockMvc.perform(get("/api/v1/search/trending-tags"))
                .andExpect(status().isOk());
    }
}
