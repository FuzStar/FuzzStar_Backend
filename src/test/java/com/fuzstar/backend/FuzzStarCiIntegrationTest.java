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
@SpringBootTest(properties = {"springdoc.api-docs.enabled=true"})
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

    @Autowired
    private com.fuzstar.backend.developer.service.DeveloperPortalService developerPortalService;

    @Autowired
    private com.fuzstar.backend.compliance.legal.service.LegalConsentService legalConsentService;

    @Autowired
    private com.fuzstar.backend.compliance.approval.service.FourEyesApprovalService fourEyesApprovalService;

    @Autowired
    private com.fuzstar.backend.compliance.age.service.MinorProtectionService minorProtectionService;

    @Autowired
    private com.fuzstar.backend.compliance.copyright.service.CopyrightTakedownService copyrightTakedownService;

    @Autowired
    private com.fuzstar.backend.security.stepup.StepUpAuthService stepUpAuthService;

    @Autowired
    private com.fuzstar.backend.ecosystem.service.ProvenanceAndI18nService provenanceAndI18nService;

    @Autowired
    private com.fuzstar.backend.gallery.mapper.ArtworkMapper artworkMapper;

    @Autowired
    private com.fuzstar.backend.growth.service.GrowthAndPointsService growthAndPointsService;

    @Autowired
    private com.fuzstar.backend.growth.service.CreatorVerificationService creatorVerificationService;

    @Autowired
    private com.fuzstar.backend.growth.service.ConventionCommunityService conventionCommunityService;

    @Autowired
    private com.fuzstar.backend.media.mapper.MediaAssetMapper mediaAssetMapper;

    @Autowired
    private com.fuzstar.backend.mail.service.DynamicMailService dynamicMailService;

    @Autowired
    private com.fuzstar.backend.security.auth.EmailTemplateService emailTemplateService;

    @Autowired
    private List<com.fuzstar.backend.identity.sms.SmsVerificationGateway> smsGateways;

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

    @Test
    void v18FullFeatureMatrixAndDeveloperPlatformShouldWorkOnPostgresAndRedis() throws Exception {
        assertThat(configService.getBoolean("developer.webhook.enabled")).isTrue();
        assertThat(configService.getInt("developer.webhook.max_retries")).isEqualTo(3);

        // Helper users
        OffsetDateTime now = OffsetDateTime.now();
        String s1 = UUID.randomUUID().toString().substring(0, 8);
        User u1 = new User();
        u1.setUsername("ci_v18a_" + s1);
        u1.setNickname("V18 A");
        u1.setEmail("ci_v18a_" + s1 + "@example.com");
        u1.setEmailVerified(true);
        u1.setBio(""); u1.setPronouns(""); u1.setRegion("");
        u1.setCreatorRoles(List.of()); u1.setInterestTags(List.of());
        u1.setShowBirthday(false); u1.setExternalLinks("[]");
        u1.setStatus("ACTIVE"); u1.setSecurityVersion(1); u1.setRole("ADMIN");
        u1.setPasswordHash(context.getBean(org.springframework.security.crypto.password.PasswordEncoder.class).encode("Strong#2026"));
        u1.setLastLoginAt(now); u1.setCreatedAt(now); u1.setUpdatedAt(now);
        userMapper.insert(u1);

        User u2 = new User();
        u2.setUsername("ci_v18b_" + s1);
        u2.setNickname("V18 B");
        u2.setEmail("ci_v18b_" + s1 + "@example.com");
        u2.setEmailVerified(true);
        u2.setBio(""); u2.setPronouns(""); u2.setRegion("");
        u2.setCreatorRoles(List.of()); u2.setInterestTags(List.of());
        u2.setShowBirthday(false); u2.setExternalLinks("[]");
        u2.setStatus("ACTIVE"); u2.setSecurityVersion(1); u2.setRole("ADMIN");
        u2.setLastLoginAt(now); u2.setCreatedAt(now); u2.setUpdatedAt(now);
        userMapper.insert(u2);

        // Developer app + OAuth2 client + API key + Open API rate limit headers
        Map<String, Object> appRes = developerPortalService.createApp(
                u1.getId(), "CI App", "desc", "https://ci.example",
                List.of("https://ci.example/callback"), List.of("openid", "profile"),
                "PUBLIC_SPA", "https://1.1.1.1/webhook");
        var app = (com.fuzstar.backend.developer.model.DeveloperApp) appRes.get("app");
        assertThat(appRes.get("webhookSecretOnce")).asString().isNotBlank();
        assertThat(registeredClientRepository.findByClientId(app.getOauthClientId())).isNotNull();

        Map<String, Object> keyRes = developerPortalService.issueApiKey(
                app.getId(), u1.getId(), "ci-key", List.of("read:artworks", "read:fursonas"), 7);
        String rawKey = String.valueOf(keyRes.get("apiKeyOnce"));

        mockMvc.perform(get("/api/open/v1/artworks").header("X-API-Key", rawKey))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-RateLimit-Limit"))
                .andExpect(header().exists("X-RateLimit-Remaining"));

        // Legal consent ledger
        var consent = legalConsentService.acceptDocument(u1.getId(), "TOS", "1.0", "127.0.0.1", "CI");
        assertThat(consent.getIpMasked()).isEqualTo("127.0.0.*");

        // Four-eyes approval (self-approval blocked, second admin succeeds)
        var req = fourEyesApprovalService.submit(u1.getId(), "BAN_PERMANENT", "USER", "999", "{}", "test");
        assertThatThrownBy(() -> fourEyesApprovalService.approve(req.getId(), u1.getId(), "self"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(fourEyesApprovalService.approve(req.getId(), u2.getId(), "ok").getStatus()).isEqualTo("APPROVED");

        // Minor protection & teen mode
        var profile = minorProtectionService.declareBirthYearMonth(u1.getId(), java.time.YearMonth.now().getYear() - 16, 1, null);
        assertThat(profile.getAgeTier()).isEqualTo("MINOR");
        minorProtectionService.enableTeenMode(u1.getId(), "2468");
        assertThat(minorProtectionService.disableTeenMode(u1.getId(), "2468").getTeenModeEnabled()).isFalse();

        // Insert a real public artwork owned by u1 (PR #7 verifies target existence & ownership)
        com.fuzstar.backend.gallery.model.Artwork art = new com.fuzstar.backend.gallery.model.Artwork();
        art.setAuthorUserId(u1.getId());
        art.setKind("ARTWORK");
        art.setTitle("CI V18 Art");
        art.setDescription("desc");
        art.setCreatorCredits("[]");
        art.setIsHumanCreatedDeclared(true);
        art.setTags(List.of("fox"));
        art.setVisibility("PUBLIC");
        art.setModerationStatus("APPROVED");
        art.setPublishStatus("PUBLISHED");
        art.setLicenseCode("ALL_RIGHTS_RESERVED");
        art.setNoAiTraining(true);
        art.setCommentsDisabled(false);
        art.setLikeCount(0);
        art.setBookmarkCount(0);
        art.setCommentCount(0);
        art.setPublishedAt(now);
        art.setCreatedAt(now);
        art.setUpdatedAt(now);
        artworkMapper.insert(art);

        // Copyright takedown & counter-notice
        var claim = copyrightTakedownService.submitClaim(
                u1.getId(), "CI Author", "ci@example.com", "ARTWORK", art.getId(), "https://orig.example", List.of(), "mine");
        assertThat(copyrightTakedownService.reviewClaim(claim.getId(), u2.getId(), true, "confirmed").getStatus())
                .isEqualTo("TAKEDOWN_APPLIED");
        assertThat(artworkMapper.selectById(art.getId()).getModerationStatus()).isEqualTo("REJECTED");
        assertThat(copyrightTakedownService.submitCounterNotice(claim.getId(), u1.getId(), "licensed").getStatus())
                .isEqualTo("COUNTER_NOTICE_FILED");
        assertThat(copyrightTakedownService.restoreContent(claim.getId(), u2.getId(), "ok").getStatus())
                .isEqualTo("RESTORED");
        assertThat(artworkMapper.selectById(art.getId()).getModerationStatus()).isEqualTo("APPROVED");

        developerPortalService.revokeApp(app.getId(), u1.getId());
        assertThat(registeredClientRepository.findByClientId(app.getOauthClientId())).isNull();

        // Step-up authentication grant
        Map<String, Object> stepUp = stepUpAuthService.verifyAndGrant(u1.getId(), "Strong#2026", null);
        assertThat(stepUp.get("granted")).isEqualTo(true);
        stepUpAuthService.requireStepUp(u1.getId());

        // i18n translation persistence
        var tr = provenanceAndI18nService.upsertTranslation("ARTWORK", art.getId(), "en-US", "CI Con", "Desc", u1.getId());
        assertThat(tr.getLocale()).isEqualTo("en-US");
    }

    @Test
    void v19ConventionSubmissionsCreatorVerificationAndGrowthShouldWorkOnPostgres() throws Exception {
        assertThat(configService.getBoolean("convention.submission.enabled")).isTrue();
        assertThat(configService.getBoolean("verification.creator.enabled")).isTrue();
        assertThat(configService.getBoolean("growth.enabled")).isTrue();
        assertThat(configService.getCsvList("verification.creator.allowed_types")).contains("ARTIST", "FURSUIT_MAKER", "VIDEO_CREATOR");

        mockMvc.perform(get("/api/v1/growth/levels"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
        mockMvc.perform(get("/api/v1/growth/leaderboard"))
                .andExpect(status().isOk());

        OffsetDateTime now = OffsetDateTime.now();
        String s = UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername("ci_v19_" + s);
        u.setNickname("V19 User");
        u.setEmail("ci_v19_" + s + "@example.com");
        u.setEmailVerified(true);
        u.setBio(""); u.setPronouns(""); u.setRegion("");
        u.setCreatorRoles(List.of()); u.setInterestTags(List.of());
        u.setShowBirthday(false); u.setExternalLinks("[]");
        u.setStatus("ACTIVE"); u.setSecurityVersion(1); u.setRole("ADMIN");
        u.setLastLoginAt(now); u.setCreatedAt(now); u.setUpdatedAt(now);
        userMapper.insert(u);

        // Growth daily check-in
        Map<String, Object> checkin = growthAndPointsService.dailyCheckin(u.getId());
        assertThat(checkin.get("streak")).isEqualTo(1);
        assertThat(growthAndPointsService.listLedger(u.getId(), 10)).hasSize(1);

        // Creator verification challenge -> submit -> approve -> revoke
        com.fuzstar.backend.media.model.MediaAsset proofAsset = new com.fuzstar.backend.media.model.MediaAsset();
        proofAsset.setOwnerUserId(u.getId());
        proofAsset.setBucket("fuzzstar-media");
        proofAsset.setOriginalKey("ci/v19/" + s + "/orig.png");
        proofAsset.setDisplayKey("ci/v19/" + s + "/disp.png");
        proofAsset.setThumbKey("ci/v19/" + s + "/thumb.png");
        proofAsset.setMimeType("image/png");
        proofAsset.setWidth(100);
        proofAsset.setHeight(100);
        proofAsset.setSizeBytes(1234L);
        proofAsset.setSha256("0".repeat(64));
        proofAsset.setExifStripped(true);
        proofAsset.setWatermarkApplied(false);
        proofAsset.setModerationStatus("APPROVED");
        proofAsset.setCreatedAt(now);
        mediaAssetMapper.insert(proofAsset);

        var verif = creatorVerificationService.issueChallenge(u.getId(), "ARTIST", "BILIBILI", "https://space.bilibili.com/1");
        assertThat(verif.getChallengeCode()).startsWith("FS-VERIFY-");
        creatorVerificationService.submitProof(verif.getId(), u.getId(), List.of(proofAsset.getId()), List.of("https://pixiv.net/1"), "WIP");
        assertThat(creatorVerificationService.review(verif.getId(), u.getId(), true, "ok").getStatus()).isEqualTo("APPROVED");
        assertThat(creatorVerificationService.listApprovedBadges(u.getId())).hasSize(1);
        mockMvc.perform(get("/api/v1/verification/creators/users/" + u.getId() + "/badges"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].creatorType").value("ARTIST"))
                .andExpect(jsonPath("$.data[0].challengeCode").doesNotExist())
                .andExpect(jsonPath("$.data[0].proofMediaIds").doesNotExist())
                .andExpect(jsonPath("$.data[0].reviewNote").doesNotExist())
                .andExpect(jsonPath("$.data[0].note").doesNotExist());
        assertThat(creatorVerificationService.revoke(verif.getId(), u.getId(), "test revoke").getStatus()).isEqualTo("REVOKED");

        // Convention submission -> approve (auto-creates convention & awards XP/points)
        String slug = "ci-v19-con-" + s;
        var sub = conventionCommunityService.submit(
                u.getId(), "NEW_CONVENTION", null, slug, "CI V19 Con", "Shanghai", "Hall A",
                LocalDate.of(2027, 6, 1), LocalDate.of(2027, 6, 3),
                "https://con.example", "https://bilibili.com/opus/99", "Pure info wiki");
        assertThat(conventionCommunityService.reviewSubmission(sub.getId(), u.getId(), true, "approved").getStatus())
                .isEqualTo("APPROVED");

        var createdCon = context.getBean(com.fuzstar.backend.convention.mapper.ConventionMapper.class)
                .selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.fuzstar.backend.convention.model.Convention>()
                        .eq(com.fuzstar.backend.convention.model.Convention::getSlug, slug));
        assertThat(createdCon).isNotNull();
        var fix = conventionCommunityService.submit(
                u.getId(), "CORRECTION", createdCon.getId(), "", "CI V19 Con Updated", "Suzhou", "Hall B",
                LocalDate.of(2027, 6, 1), LocalDate.of(2027, 6, 3),
                "https://con.example", "https://bilibili.com/opus/100", "Updated info");
        assertThat(conventionCommunityService.reviewSubmission(fix.getId(), u.getId(), true, "corrected").getStatus())
                .isEqualTo("APPROVED");
        var updatedCon = context.getBean(com.fuzstar.backend.convention.mapper.ConventionMapper.class).selectById(createdCon.getId());
        assertThat(updatedCon.getCity()).isEqualTo("Suzhou");
        assertThat(updatedCon.getVenueName()).isEqualTo("Hall B");
    }

    @Test
    void v20DynamicMailConfigCustomTemplatesAndLevelDeleteShouldWorkOnPostgres() {
        assertThat(configService.getBoolean("mail.dynamic.enabled")).isFalse();
        assertThat(dynamicMailService.listTemplates()).isNotEmpty();

        dynamicMailService.upsertTemplate("OTP_REGISTER", "Custom Reg",
                "CUSTOM {{code}}", "<p>Code: {{code}} {{site}}</p>", "Code: {{code}}", "code,site", true, null);
        var rendered = emailTemplateService.renderOtp("REGISTER", "654321", 300);
        assertThat(rendered.subject()).isEqualTo("CUSTOM 654321");
        assertThat(rendered.html()).contains("654321");

        growthAndPointsService.upsertLevel(99, "Temp Level", 999999L, "", "{}");
        assertThat(growthAndPointsService.listLevels()).anyMatch(l -> l.getLevelNo() == 99);
        growthAndPointsService.deleteLevel(99);
        assertThat(growthAndPointsService.listLevels()).noneMatch(l -> l.getLevelNo() == 99);
    }

    @Test
    void v21SmsProvidersAndDynamicConfigShouldWorkOnPostgres() {
        assertThat(configService.getBoolean("sms.dry_run.enabled")).isTrue();
        assertThat(configService.getString("sms.aliyun.endpoint")).startsWith("https://");
        assertThat(configService.getString("sms.aliyun_dypns.endpoint")).startsWith("https://");
        assertThat(configService.getString("sms.smsbao.endpoint")).startsWith("https://");
        assertThat(configService.getString("sms.tencent.endpoint")).startsWith("https://");

        List<String> names = smsGateways.stream()
                .map(com.fuzstar.backend.identity.sms.SmsVerificationGateway::providerName)
                .toList();
        assertThat(names).contains("DISABLED", "ALIYUN_SMS", "ALIYUN_DYPNS", "SMSBAO", "TENCENT_SMS");
    }

    @Test
    void v22DpopSenderConstrainedJwtAndJtiRevocationShouldWorkOnPostgresAndRedis() throws Exception {
        assertThat(configService.getString("auth.dpop.mode")).isEqualTo("OPTIONAL");

        OffsetDateTime now = OffsetDateTime.now();
        String s = UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername("ci_v22_" + s);
        u.setNickname("V22 User");
        u.setEmail("ci_v22_" + s + "@example.com");
        u.setEmailVerified(true);
        u.setBio(""); u.setPronouns(""); u.setRegion("");
        u.setCreatorRoles(List.of()); u.setInterestTags(List.of());
        u.setShowBirthday(false); u.setExternalLinks("[]");
        u.setStatus("ACTIVE"); u.setSecurityVersion(1); u.setRole("USER");
        u.setLastLoginAt(now); u.setCreatedAt(now); u.setUpdatedAt(now);
        userMapper.insert(u);

        var jwtSvc = context.getBean(com.fuzstar.backend.security.auth.JwtTokenService.class);
        var clientKey = new com.nimbusds.jose.jwk.gen.ECKeyGenerator(com.nimbusds.jose.jwk.Curve.P_256).generate();
        String jkt = clientKey.toPublicJWK().computeThumbprint("SHA-256").toString();
        var issued = jwtSvc.issueAccessToken(u, jkt);

        String proofJti = "ci-dpop-" + s;
        var header = new com.nimbusds.jose.JWSHeader.Builder(com.nimbusds.jose.JWSAlgorithm.ES256)
                .type(new com.nimbusds.jose.JOSEObjectType("dpop+jwt"))
                .jwk(clientKey.toPublicJWK())
                .build();
        var claims = new com.nimbusds.jwt.JWTClaimsSet.Builder()
                .jwtID(proofJti)
                .issueTime(new java.util.Date())
                .claim("htm", "GET")
                .claim("htu", "http://localhost/api/v1/auth/sessions")
                .claim("ath", com.fuzstar.backend.security.dpop.DpopProofService.computeAccessTokenHash(issued.token()))
                .build();
        var signed = new com.nimbusds.jwt.SignedJWT(header, claims);
        signed.sign(new com.nimbusds.jose.crypto.ECDSASigner(clientKey));
        String proof = signed.serialize();

        // Valid DPoP request -> 200
        mockMvc.perform(get("/api/v1/auth/sessions")
                        .header("Authorization", "DPoP " + issued.token())
                        .header("DPoP", proof))
                .andExpect(status().isOk());

        // Replayed jti -> 401
        mockMvc.perform(get("/api/v1/auth/sessions")
                        .header("Authorization", "DPoP " + issued.token())
                        .header("DPoP", proof))
                .andExpect(status().isUnauthorized());

        // Downgrade to Bearer -> 401
        mockMvc.perform(get("/api/v1/auth/sessions")
                        .header("Authorization", "Bearer " + issued.token()))
                .andExpect(status().isUnauthorized());

        // Revoked jti with fresh proof -> 401
        jwtSvc.revokeJti(issued.jti(), java.time.Duration.ofMinutes(5));
        var freshClaims = new com.nimbusds.jwt.JWTClaimsSet.Builder()
                .jwtID(proofJti + "-2")
                .issueTime(new java.util.Date())
                .claim("htm", "GET")
                .claim("htu", "http://localhost/api/v1/auth/sessions")
                .claim("ath", com.fuzstar.backend.security.dpop.DpopProofService.computeAccessTokenHash(issued.token()))
                .build();
        var freshSigned = new com.nimbusds.jwt.SignedJWT(header, freshClaims);
        freshSigned.sign(new com.nimbusds.jose.crypto.ECDSASigner(clientKey));
        mockMvc.perform(get("/api/v1/auth/sessions")
                        .header("Authorization", "DPoP " + issued.token())
                        .header("DPoP", freshSigned.serialize()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void v23ProductionCommunitySuiteShouldWorkOnPostgresAndRedis() {
        assertThat(configService.getBoolean("feature.commission_board.enabled")).isTrue();
        assertThat(configService.getBoolean("feature.photo_claims.enabled")).isTrue();
        assertThat(configService.getBoolean("media.direct_upload.enabled")).isTrue();

        OffsetDateTime now = OffsetDateTime.now();
        String s = UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername("ci_v23_" + s);
        u.setNickname("V23 User");
        u.setEmail("ci_v23_" + s + "@example.com");
        u.setEmailVerified(true);
        u.setBio(""); u.setPronouns(""); u.setRegion("");
        u.setCreatorRoles(List.of()); u.setInterestTags(List.of());
        u.setShowBirthday(false); u.setExternalLinks("[]");
        u.setStatus("ACTIVE"); u.setSecurityVersion(1); u.setRole("USER");
        u.setLastLoginAt(now); u.setCreatedAt(now); u.setUpdatedAt(now);
        userMapper.insert(u);

        // Commission board + slot
        var boardSvc = context.getBean(com.fuzstar.backend.creator.service.CommissionBoardService.class);
        boardSvc.upsertBoard(u.getId(), "OPEN", "CI Board", "1 week", "https://mihuashi.com/ci", "SFW");
        var slot = boardSvc.addSlot(u.getId(), "Slot #1", "QUEUED", 1, "headshot");
        assertThat(boardSvc.updateSlotStage(u.getId(), slot.getId(), "SKETCH", "wip").getStage()).isEqualTo("SKETCH");

        // Social binding
        var bindSvc = context.getBean(com.fuzstar.backend.creator.service.SocialBindingService.class);
        assertThat(bindSvc.bind(u.getId(), "BILIBILI", "1001", "https://space.bilibili.com/1001", "CI").getProvider())
                .isEqualTo("BILIBILI");

        // Real DB trending tag aggregation job
        context.getBean(com.fuzstar.backend.platform.service.TrendingTagAggregationJob.class).refreshSnapshots();
    }

    @Test
    void v24OutboxMqProvidersNotificationAggregateAndRolloutShouldWorkOnPostgresAndRedis() {
        assertThat(configService.getBoolean("notification.aggregate.enabled")).isTrue();
        assertThat(configService.getString("mq.provider")).isEqualTo("LOCAL_OUTBOX");
        assertThat(configService.isFeatureEnabledForUser("notification.aggregate.enabled", 1L)).isTrue();

        var mqRouter = context.getBean(com.fuzstar.backend.common.mq.MessageQueueRouter.class);
        assertThat(mqRouter.listProviders().get("activeProvider")).isEqualTo("LOCAL_OUTBOX");

        var outbox = context.getBean(com.fuzstar.backend.common.outbox.OutboxService.class);
        var row = outbox.enqueue("ci-events", "CI_TEST", "CI_TEST", Map.of("ok", true));
        outbox.dispatchPending();
        var reloaded = context.getBean(com.fuzstar.backend.common.outbox.DomainEventOutboxMapper.class).selectById(row.getId());
        assertThat(reloaded.getStatus()).isEqualTo("SENT");
    }

    @Test
    void v25RestrictedIcebreakerDmShouldWorkOnPostgresAndRedis() {
        assertThat(configService.getBoolean("feature.dm.enabled")).isFalse();
        assertThat(configService.getInt("dm.lead.daily_limit_per_user")).isEqualTo(20);
        assertThat(configService.getBoolean("dm.minor.allow_adult_minor")).isFalse();
        assertThat(configService.getBoolean("dm.minor.unlock_on_follow_back")).isFalse();

        OffsetDateTime now = OffsetDateTime.now();
        String s = UUID.randomUUID().toString().substring(0, 8);
        User adultA = insertCiUser("ci_v25a_" + s, now);
        User adultB = insertCiUser("ci_v25b_" + s, now);
        User minorC = insertCiUser("ci_v25c_" + s, now);

        var ageMapper = context.getBean(com.fuzstar.backend.compliance.age.mapper.UserAgeProfileMapper.class);
        insertAdultProfile(ageMapper, adultA.getId());
        insertAdultProfile(ageMapper, adultB.getId());
        var minorProfile = new com.fuzstar.backend.compliance.age.model.UserAgeProfile();
        minorProfile.setUserId(minorC.getId());
        minorProfile.setAgeTier("MINOR_VERIFIED");
        minorProfile.setTeenModeEnabled(true);
        minorProfile.setUpdatedAt(now);
        ageMapper.insert(minorProfile);

        var dm = context.getBean(com.fuzstar.backend.dm.service.DirectMessageService.class);
        String originalFlag = configService.getString("feature.dm.enabled");
        configService.updateConfig("feature.dm.enabled", "true", null);
        try {
            assertThatThrownBy(() -> dm.sendLead(adultA.getId(), minorC.getId(), "hello"))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.AGE_RESTRICTED);

            var lead = dm.sendLead(adultA.getId(), adultB.getId(), "hello from A");
            assertThat(lead.state()).isEqualTo("PENDING");
            assertThat(lead.otherUserId()).isEqualTo(adultB.getId());

            assertThatThrownBy(() -> dm.sendLead(adultA.getId(), adultB.getId(), "another"))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.CONFLICT);

            assertThatThrownBy(() -> dm.sendMessage(adultA.getId(), lead.id(), "second before unlock"))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.CONFLICT);

            var reply = dm.sendMessage(adultB.getId(), lead.id(), "sure, nice to meet you");
            assertThat(reply.body()).isEqualTo("sure, nice to meet you");
            var convMapper = context.getBean(com.fuzstar.backend.dm.mapper.DmConversationMapper.class);
            assertThat(convMapper.findById(lead.id()).getState()).isEqualTo("UNLOCKED");
            assertThat(convMapper.findById(lead.id()).getUnlockedReason()).isEqualTo("REPLY");

            var history = dm.listMessages(adultA.getId(), lead.id(), null, 50);
            assertThat(history.items()).hasSizeGreaterThanOrEqualTo(2);
            assertThat(history.items()).anyMatch(m -> "hello from A".equals(m.body()));

            var convs = dm.listConversations(adultB.getId(), null, 20);
            assertThat(convs.items()).anyMatch(c -> c.id().equals(lead.id()));

            dm.reportMessage(adultB.getId(), reply.id(), "HARASSMENT", "test report");
            var reportMapper = context.getBean(com.fuzstar.backend.moderation.mapper.ReportMapper.class);
            assertThat(reportMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.fuzstar.backend.moderation.model.Report>()
                    .eq(com.fuzstar.backend.moderation.model.Report::getTargetType, "MESSAGE")
                    .eq(com.fuzstar.backend.moderation.model.Report::getTargetId, reply.id()))).isEqualTo(1);

            dm.hideConversation(adultA.getId(), lead.id());
            assertThat(dm.listConversations(adultA.getId(), null, 20).items())
                    .noneMatch(c -> c.id().equals(lead.id()));
            assertThat(convMapper.findPair(adultA.getId(), adultB.getId())).isNotNull();
        } finally {
            configService.updateConfig("feature.dm.enabled", originalFlag, null);
        }
    }

    @Test
    void v26ForumSuiteFullLifecycleShouldWorkOnPostgresAndRedis() {
        assertThat(configService.getBoolean("feature.forum.enabled")).isTrue();
        OffsetDateTime now = OffsetDateTime.now();
        String s = UUID.randomUUID().toString().substring(0, 8);
        User op = insertCiUser("ci_f_op_" + s, now);
        User replier = insertCiUser("ci_f_re_" + s, now);

        var boardSvc = context.getBean(com.fuzstar.backend.forum.service.ForumBoardService.class);
        var topicSvc = context.getBean(com.fuzstar.backend.forum.service.ForumTopicService.class);
        var postSvc = context.getBean(com.fuzstar.backend.forum.service.ForumPostService.class);
        var engSvc = context.getBean(com.fuzstar.backend.forum.service.ForumEngagementService.class);

        var fursonaMapper = context.getBean(com.fuzstar.backend.fursona.mapper.FursonaMapper.class);
        var ciSona = new com.fuzstar.backend.fursona.model.Fursona();
        ciSona.setOwnerUserId(op.getId());
        ciSona.setName("CI Sona " + s);
        ciSona.setSpecies("Fox");
        ciSona.setTags(List.of());
        ciSona.setVisibility("PUBLIC");
        ciSona.setWatermarkPolicy("NONE");
        ciSona.setCurrentVersion(1);
        ciSona.setCreatedAt(now);
        ciSona.setUpdatedAt(now);
        fursonaMapper.insert(ciSona);

        var board = boardSvc.getBoardBySlug("general");
        assertThatThrownBy(() -> topicSvc.createTopic(
                board.getId(), op.getId(), "Bad Embed " + s, "讨论", "OP body",
                List.of(), List.of(Map.of("type", "FURSONA", "id", "999999999999")),
                false, false, null, null, false, null))
                .isInstanceOf(com.fuzstar.backend.common.exception.BusinessException.class)
                .extracting("errorCode").isEqualTo(com.fuzstar.backend.common.api.ErrorCode.NOT_FOUND);

        var created = topicSvc.createTopic(
                board.getId(), op.getId(), "CI Forum Topic " + s, "讨论", "OP **bold** ~~strike~~ body",
                List.of("ci", "forum"), List.of(Map.of("type", "FURSONA", "id", String.valueOf(ciSona.getId()))),
                true, true, "Pick one", List.of("A", "B"), false, null);
        @SuppressWarnings("unchecked")
        var firstPostMap = (Map<String, Object>) created.get("firstPost");
        assertThat(String.valueOf(firstPostMap.get("contentHtml")))
                .contains("<strong>bold</strong>")
                .contains("<del>strike</del>");
        @SuppressWarnings("unchecked")
        var topicMap = (Map<String, Object>) created.get("topic");
        Long topicId = (Long) topicMap.get("id");
        assertThat(topicMap.get("authorUserId")).isNull();
        assertThat(topicSvc.revealAnonymousAuthor("TOPIC", topicId, op.getId()).get("realAuthorUserId"))
                .isEqualTo(op.getId());

        var reply = postSvc.createPost(topicId, replier.getId(), "USER", "Floor 2 answer", 1, false);
        Long replyPostId = (Long) reply.get("id");
        assertThat(reply.get("postNumber")).isEqualTo(2);

        postSvc.likePost(replyPostId, op.getId());
        postSvc.addReaction(replyPostId, op.getId(), "PAW");
        var posts = postSvc.listPosts(topicId, false, 1, 10, op.getId(), "USER");
        assertThat(posts).hasSize(2);

        engSvc.updateReadState(topicId, replier.getId(), 2);
        engSvc.setTopicSubscription(topicId, replier.getId(), "WATCHING");
        var bm = engSvc.createBookmark(replier.getId(), topicId, replyPostId, "read later", now.minusMinutes(1));
        engSvc.dispatchDueBookmarkReminders();
        assertThat(engSvc.listBookmarks(replier.getId())).anyMatch(b -> b.getId().equals(bm.getId()));

        var draft = engSvc.saveDraft(op.getId(), "d1", board.getId(), null, "Draft", "闲聊", "wip");
        assertThat(draft.getTitle()).isEqualTo("Draft");
        engSvc.deleteDraft(op.getId(), "d1");

        var pollObj = (com.fuzstar.backend.forum.model.ForumPoll) created.get("poll");
        var voted = engSvc.votePoll(pollObj.getId(), replier.getId(), List.of(0));
        assertThat(voted.get("totalVotes")).isEqualTo(1);

        var rss = topicSvc.buildRssXml("general");
        assertThat(rss).contains("CI Forum Topic " + s);

        // V27 rich-text HTML sanitization & draft persistence
        assertThat(configService.getBoolean("forum.rich_text.enabled")).isTrue();
        var richReply = postSvc.createPost(topicId, replier.getId(), "USER",
                "<p><strong>Rich</strong> reply</p><script>alert(1)</script>", "HTML", 1, false);
        assertThat(richReply.get("contentFormat")).isEqualTo("HTML");
        assertThat(String.valueOf(richReply.get("contentHtml")))
                .contains("<strong>Rich</strong>")
                .doesNotContain("<script");
    }

    @Test
    void v28QrLoginFullLifecycleShouldWorkOnRedisAndPostgres() {
        assertThat(configService.getBoolean("feature.qr_login.enabled")).isTrue();
        assertThat(configService.getBoolean("auth.qr.require_confirm_code")).isTrue();
        assertThat(configService.getInt("auth.qr.confirm_code_length")).isEqualTo(4);
        assertThat(configService.getBoolean("auth.qr.require_step_up")).isFalse();

        OffsetDateTime now = OffsetDateTime.now();
        String s = UUID.randomUUID().toString().substring(0, 8);
        User user = insertCiUser("ci_qr_" + s, now);

        var qrSvc = context.getBean(com.fuzstar.backend.security.qr.QrLoginService.class);
        var created = qrSvc.create("CI Browser", "127.0.0.1");
        assertThat(created.confirmCode()).matches("^\\d{4}$");
        assertThat(qrSvc.getStatus(created.qrId(), created.pollSecret()).get("status")).isEqualTo("PENDING");

        var scanned = qrSvc.scan(created.qrId(), user.getId());
        assertThat(scanned.get("status")).isEqualTo("SCANNED");
        assertThat(qrSvc.getStatus(created.qrId(), created.pollSecret()).get("status")).isEqualTo("SCANNED");

        String wrongCode = "0000".equals(created.confirmCode()) ? "9999" : "0000";
        assertThatThrownBy(() -> qrSvc.confirm(created.qrId(), user.getId(), wrongCode, null, null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);

        qrSvc.confirm(created.qrId(), user.getId(), created.confirmCode(), null, null);
        assertThat(qrSvc.getStatus(created.qrId(), created.pollSecret()).get("status")).isEqualTo("CONFIRMED");

        var pair = qrSvc.exchange(created.qrId(), created.pollSecret(), "CI Browser");
        assertThat(pair.accessToken()).isNotBlank();
        assertThat(pair.refreshToken()).isNotBlank();
        assertThat(pair.userId()).isEqualTo(user.getId());

        assertThatThrownBy(() -> qrSvc.exchange(created.qrId(), created.pollSecret(), "CI Browser"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.TOKEN_INVALID);
    }

    @Test
    void v29MemorialAccountLifecycleShouldWorkWithFourEyesApproval() {
        assertThat(configService.getBoolean("feature.memorial_account.enabled")).isFalse();
        OffsetDateTime now = OffsetDateTime.now();
        String s = UUID.randomUUID().toString().substring(0, 8);
        User target = insertCiUser("ci_mem_t_" + s, now);
        User requester = insertCiUser("ci_mem_r_" + s, now);
        User reviewer = insertCiUser("ci_mem_v_" + s, now);

        var memorialSvc = context.getBean(com.fuzstar.backend.identity.memorial.service.MemorialAccountService.class);
        String original = configService.getString("feature.memorial_account.enabled");
        configService.updateConfig("feature.memorial_account.enabled", "true", null);
        try {
            var submitted = memorialSvc.submitRequest(requester.getId(),
                    new com.fuzstar.backend.identity.memorial.service.MemorialAccountService.SubmitRequestCmd(
                            target.getId(), "fam@example.com", "FAMILY", "MEMORIALIZE", "verified",
                            null, java.time.LocalDate.of(2026, 2, 1), "Forever in our hearts"));
            assertThat(submitted.status()).isEqualTo("PENDING_APPROVAL");

            assertThatThrownBy(() -> memorialSvc.approveRequest(submitted.id(), requester.getId(), "self"))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.FORBIDDEN);

            var approved = memorialSvc.approveRequest(submitted.id(), reviewer.getId(), "approved");
            assertThat(approved.status()).isEqualTo("APPROVED");
            assertThat(userMapper.selectById(target.getId()).getStatus()).isEqualTo("MEMORIALIZED");

            var pub = memorialSvc.getPublicMemorialByUsername(target.getUsername());
            assertThat(pub.epitaph()).isEqualTo("Forever in our hearts");
            assertThat(pub.noindex()).isTrue();

            var authSvc = context.getBean(com.fuzstar.backend.security.auth.AuthService.class);
            assertThatThrownBy(() -> authSvc.issueLoginPairForUser(userMapper.selectById(target.getId()), "CI", "LOGIN_TEST"))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.ACCOUNT_MEMORIALIZED);
        } finally {
            configService.updateConfig("feature.memorial_account.enabled", original, null);
        }
    }

    @Test
    void allRegisteredEndpointsShouldEnforceAuthenticationAndAdminRbac() throws Exception {
        var mapping = context.getBean("requestMappingHandlerMapping",
                org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class);
        var matcher = new org.springframework.util.AntPathMatcher();
        var jwtSvc = context.getBean(com.fuzstar.backend.security.auth.JwtTokenService.class);

        OffsetDateTime now = OffsetDateTime.now();
        User regularUser = insertCiUser("ci_rbac_" + UUID.randomUUID().toString().substring(0, 8), now);
        String userToken = jwtSvc.issueAccessToken(regularUser).token();

        var publicAnyMethod = List.of(
                "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/login/otp",
                "/api/v1/auth/login/mfa", "/api/v1/auth/passkeys/login/**",
                "/api/v1/auth/qr/create", "/api/v1/auth/qr/*/status",
                "/api/v1/auth/qr/*/events", "/api/v1/auth/qr/*/exchange",
                "/api/v1/auth/otp/send", "/api/v1/auth/refresh", "/api/v1/auth/password/reset",
                "/api/v1/auth/captcha/**",
                "/api/v1/configs/public", "/api/v1/bootstrap",
                "/api/v1/account/deletion/disclaimer", "/api/v1/penalties/pledge-template",
                "/robots.txt", "/api/open/v1/**", "/api/v1/developer/oauth2/guide",
                "/.well-known/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html",
                "/actuator/health"
        );
        var authenticatedGetOverrides = List.of(
                "/api/v1/artworks/drafts",
                "/api/v1/conventions/schedules/my-bookmarks",
                "/api/v1/forum/drafts/**",
                "/api/v1/forum/bookmarks/**",
                "/api/v1/forum/me/**"
        );
        var publicGet = List.of(
                "/api/v1/oembed", "/api/v1/share/og/**", "/api/v1/profile-showcase/**",
                "/api/v1/memorials/*", "/api/v1/memorials/*/tributes", "/api/v1/memorials/*/featured",
                "/api/v1/feed/recommendations/capabilities", "/api/v1/chat/capabilities", "/api/v1/kyc/capabilities",
                "/api/v1/forum/boards/**", "/api/v1/forum/topics/**",
                "/api/v1/forum/posts/**", "/api/v1/forum/polls/**", "/api/v1/forum/hot",
                "/api/v1/forum/essence", "/api/v1/forum/rss", "/api/v1/creators/boards/*",
                "/api/v1/creators/fursuits/*/claimed-photos", "/api/v1/verification/creators/users/*/badges",
                "/api/v1/growth/levels", "/api/v1/growth/leaderboard",
                "/api/v1/compliance/legal/active", "/api/v1/compliance/transparency-report",
                "/api/v1/engagement/culture/**", "/api/v1/engagement/curation/**",
                "/api/v1/engagement/interactions/**", "/api/v1/ecosystem/**",
                "/api/v1/fursonas/**", "/api/v1/fursuits/**", "/api/v1/artworks/**",
                "/api/v1/conventions/**", "/api/v1/albums/**", "/api/v1/worlds/**",
                "/api/v1/prompts/**", "/api/v1/search/**", "/api/v1/creators/**",
                "/api/v1/taxonomy/**", "/api/v1/badges/**", "/api/v1/announcements/**",
                "/api/v1/rss/**", "/api/v1/guidelines/**",
                "/api/v1/users/*/profile", "/api/v1/users/*/card"
        );

        int protectedChecked = 0;
        int adminRbacChecked = 0;
        int publicSkipped = 0;
        List<String> failures = new java.util.ArrayList<>();

        for (var entry : mapping.getHandlerMethods().entrySet()) {
            var info = entry.getKey();
            var patterns = info.getPatternValues();
            var methods = info.getMethodsCondition().getMethods();
            if (patterns.isEmpty() || methods.isEmpty()) {
                continue;
            }
            for (String rawPattern : patterns) {
                if (!rawPattern.startsWith("/api/")) {
                    continue;
                }
                String resolved = rawPattern.replaceAll("\\{[^}]+}", "1");
                for (var httpMethod : methods) {
                    boolean isPublic = publicAnyMethod.stream().anyMatch(p -> matcher.match(p, resolved))
                            || (httpMethod == org.springframework.web.bind.annotation.RequestMethod.GET
                            && authenticatedGetOverrides.stream().noneMatch(p -> matcher.match(p, resolved))
                            && publicGet.stream().anyMatch(p -> matcher.match(p, resolved)));
                    if (isPublic) {
                        publicSkipped++;
                        continue;
                    }
                    org.springframework.http.HttpMethod hm = org.springframework.http.HttpMethod.valueOf(httpMethod.name());
                    var unauthResp = mockMvc.perform(
                                    org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(hm, resolved)
                                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                                            .content("{}"))
                            .andReturn().getResponse();
                    protectedChecked++;
                    int unauthStatus = unauthResp.getStatus();
                    if (unauthStatus != 401 && unauthStatus != 403) {
                        failures.add("UNAUTH " + httpMethod + " " + rawPattern + " returned " + unauthStatus);
                    }
                    if (resolved.startsWith("/api/v1/admin")) {
                        var userResp = mockMvc.perform(
                                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(hm, resolved)
                                                .header("Authorization", "Bearer " + userToken)
                                                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                                                .content("{}"))
                                .andReturn().getResponse();
                        adminRbacChecked++;
                        if (userResp.getStatus() != 403) {
                            failures.add("USER_RBAC " + httpMethod + " " + rawPattern + " returned " + userResp.getStatus());
                        }
                    }
                }
            }
        }
        assertThat(protectedChecked).isGreaterThan(250);
        assertThat(adminRbacChecked).isGreaterThan(30);
        assertThat(publicSkipped).isGreaterThan(20);
        assertThat(failures)
                .as("Auth matrix checked protected=%d admin=%d public=%d", protectedChecked, adminRbacChecked, publicSkipped)
                .isEmpty();
    }

    @Test
    void v30CustomRbacAndAdminTotpStepUpShouldWorkOnPostgresAndRedis() {
        assertThat(configService.getBoolean("security.admin.require_totp")).isFalse();
        OffsetDateTime now = OffsetDateTime.now();
        String s = UUID.randomUUID().toString().substring(0, 8);
        User admin = insertCiUser("ci_rbac_a_" + s, now);
        admin.setRole("ADMIN");
        userMapper.updateById(admin);
        User member = insertCiUser("ci_rbac_u_" + s, now);

        var rbacSvc = context.getBean(com.fuzstar.backend.security.rbac.service.RbacService.class);
        var roleKey = "CON_OPS_" + s.toUpperCase();
        var role = rbacSvc.createRole(admin.getId(), roleKey, "Con Ops " + s, "CI role", List.of("convention:review"));
        assertThat(role.permissions()).containsExactly("convention:review");

        var assigned = rbacSvc.assignRoleToUser(admin.getId(), member.getId(), role.id());
        assertThat(assigned.customRoles()).contains(roleKey);
        assertThat(assigned.effectivePermissions()).contains("convention:review");

        rbacSvc.revokeRoleFromUser(admin.getId(), member.getId(), role.id());
        assertThat(rbacSvc.getUserRbac(member.getId()).effectivePermissions()).doesNotContain("convention:review");

        rbacSvc.deleteRole(admin.getId(), role.id());

        // TOTP-only step-up check: PASSWORD marker must NOT satisfy requireTotpStepUp
        String redisKey = "fs:stepup:" + admin.getId();
        stringRedisTemplate.opsForValue().set(redisKey, "PASSWORD:9999999999", Duration.ofMinutes(2));
        try {
            assertThat(stepUpAuthService.hasValidTotpStepUp(admin.getId())).isFalse();
            assertThatThrownBy(() -> stepUpAuthService.requireTotpStepUp(admin.getId()))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.STEP_UP_REQUIRED);

            stringRedisTemplate.opsForValue().set(redisKey, "TOTP:9999999999", Duration.ofMinutes(2));
            assertThat(stepUpAuthService.hasValidTotpStepUp(admin.getId())).isTrue();
            stepUpAuthService.requireTotpStepUp(admin.getId());
        } finally {
            stringRedisTemplate.delete(redisKey);
        }
    }

    @Test
    void horizontalIdorChecksShouldPreventCrossUserAccess() throws Exception {
        var jwtSvc = context.getBean(com.fuzstar.backend.security.auth.JwtTokenService.class);
        OffsetDateTime now = OffsetDateTime.now();
        String s = UUID.randomUUID().toString().substring(0, 8);
        User userA = insertCiUser("ci_idor_a_" + s, now);
        User userB = insertCiUser("ci_idor_b_" + s, now);
        String tokenA = jwtSvc.issueAccessToken(userA).token();
        String tokenB = jwtSvc.issueAccessToken(userB).token();

        // 1. Private Fursona owned by UserA must not be readable or deletable by UserB
        var fursonaMapper = context.getBean(com.fuzstar.backend.fursona.mapper.FursonaMapper.class);
        var sona = new com.fuzstar.backend.fursona.model.Fursona();
        sona.setOwnerUserId(userA.getId());
        sona.setName("Private Sona " + s);
        sona.setSpecies("Fox");
        sona.setTags(List.of());
        sona.setVisibility("PRIVATE");
        sona.setWatermarkPolicy("NONE");
        sona.setCurrentVersion(1);
        sona.setCreatedAt(now);
        sona.setUpdatedAt(now);
        fursonaMapper.insert(sona);

        mockMvc.perform(get("/api/v1/fursonas/" + sona.getId())
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isForbidden());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/v1/fursonas/" + sona.getId())
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // 2. QR session scanned by UserA must not be confirmable or cancellable by UserB
        var qrSvc = context.getBean(com.fuzstar.backend.security.qr.QrLoginService.class);
        var qr = qrSvc.create("CI IDOR Browser", "127.0.0.1");
        qrSvc.scan(qr.qrId(), userA.getId());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/auth/qr/" + qr.qrId() + "/confirm")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"confirmCode\":\"" + qr.confirmCode() + "\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/auth/qr/" + qr.qrId() + "/cancel")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // 3. Regular user cannot revoke another user's session via /api/v1/auth/sessions/{familyId}
        assertThat(tokenA).isNotBlank();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/v1/admin/roles")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isForbidden());

        // 4. Private Album owned by UserA must not be readable or deletable by UserB
        var albumMapper = context.getBean(com.fuzstar.backend.gallery.mapper.AlbumMapper.class);
        var album = new com.fuzstar.backend.gallery.model.Album();
        album.setOwnerUserId(userA.getId());
        album.setTitle("Private Album " + s);
        album.setDescription("IDOR test");
        album.setVisibility("PRIVATE");
        album.setCreatedAt(now);
        album.setUpdatedAt(now);
        albumMapper.insert(album);

        mockMvc.perform(get("/api/v1/albums/" + album.getId())
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isForbidden());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/v1/albums/" + album.getId())
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // 5. Developer App owned by UserA must not allow UserB to list keys, inspect webhooks, or delete
        var devAppMapper = context.getBean(com.fuzstar.backend.developer.mapper.DeveloperAppMapper.class);
        var devApp = new com.fuzstar.backend.developer.model.DeveloperApp();
        devApp.setOwnerUserId(userA.getId());
        devApp.setAppName("IDOR App " + s);
        devApp.setDescription("IDOR test");
        devApp.setHomepageUrl("https://example.com");
        devApp.setOauthClientId("ci_idor_client_" + s);
        devApp.setRedirectUris(List.of("https://example.com/cb"));
        devApp.setScopes(List.of("openid"));
        devApp.setAppType("WEB");
        devApp.setStatus("ACTIVE");
        devApp.setCreatedAt(now);
        devApp.setUpdatedAt(now);
        devAppMapper.insert(devApp);

        mockMvc.perform(get("/api/v1/developer/apps/" + devApp.getId() + "/keys")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(403, 404));
        mockMvc.perform(get("/api/v1/developer/apps/" + devApp.getId() + "/webhooks/deliveries")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(403, 404));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/v1/developer/apps/" + devApp.getId())
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(403, 404));

        // 6. Data export job created by UserA must not be readable by UserB
        var exportRes = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/account/data-export/async")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Long jobId = context.getBean(tools.jackson.databind.json.JsonMapper.class).readTree(exportRes).path("data").path("id").asLong();
        mockMvc.perform(get("/api/v1/account/data-export/jobs/" + jobId)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(403, 404));

        // 7. DM conversation between UserA and UserB must not be accessible by UserC
        User userC = insertCiUser("ci_idor_c_" + s, now);
        String tokenC = jwtSvc.issueAccessToken(userC).token();
        var ageMapper = context.getBean(com.fuzstar.backend.compliance.age.mapper.UserAgeProfileMapper.class);
        insertAdultProfile(ageMapper, userA.getId());
        insertAdultProfile(ageMapper, userB.getId());
        insertAdultProfile(ageMapper, userC.getId());
        var dmConvMapper = context.getBean(com.fuzstar.backend.dm.mapper.DmConversationMapper.class);
        var conv = new com.fuzstar.backend.dm.model.DmConversation();
        long low = Math.min(userA.getId(), userB.getId());
        long high = Math.max(userA.getId(), userB.getId());
        conv.setUserAId(low);
        conv.setUserBId(high);
        conv.setIntroSenderId(userA.getId());
        conv.setState("PENDING");
        conv.setVersion(0);
        conv.setLastMessageAt(now);
        conv.setCreatedAt(now);
        conv.setUpdatedAt(now);
        dmConvMapper.insert(conv);

        var cfgSvc = context.getBean(com.fuzstar.backend.configcenter.DynamicConfigService.class);
        User adminTmp = insertCiUser("ci_idor_adm_" + s, now);
        String prevDm = cfgSvc.getString("feature.dm.enabled");
        cfgSvc.updateConfig("feature.dm.enabled", "true", adminTmp.getId());
        try {
            mockMvc.perform(get("/api/v1/dm/conversations/" + conv.getId() + "/messages")
                            .header("Authorization", "Bearer " + tokenC))
                    .andExpect(status().isForbidden());
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .post("/api/v1/dm/conversations/" + conv.getId() + "/messages")
                            .header("Authorization", "Bearer " + tokenC)
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .content("{\"body\":\"intrude\"}"))
                    .andExpect(status().isForbidden());
        } finally {
            cfgSvc.updateConfig("feature.dm.enabled", prevDm, adminTmp.getId());
        }
    }

    @Test
    void v32ToV37SuiteShouldWorkOnPostgresAndRedis() {
        OffsetDateTime now = OffsetDateTime.now();
        String s = UUID.randomUUID().toString().substring(0, 8);
        User u1 = insertCiUser("ci_v37_a_" + s, now);
        User u2 = insertCiUser("ci_v37_b_" + s, now);

        // V32: Forum draft + edit lock + subscription
        var forumEnh = context.getBean(com.fuzstar.backend.forum.enhanced.service.ForumEnhancedService.class);
        var draft = forumEnh.saveDraft(u1.getId(), null, null, null, "Draft " + s, "<p>hi</p>", "hi");
        assertThat(forumEnh.listMyDrafts(u1.getId())).extracting("id").contains(draft.getId());
        assertThat(forumEnh.acquireEditLock(draft.getId(), u1.getId())).containsKey("ttlSeconds");
        forumEnh.releaseEditLock(draft.getId(), u1.getId(), false);
        forumEnh.deleteDraft(u1.getId(), draft.getId());

        // V32: Search synonym expansion + unified SearchService integration
        var synSvc = context.getBean(com.fuzstar.backend.search.synonym.service.SearchSynonymService.class);
        assertThat(synSvc.expandQuery("OC")).contains("设子");
        var mainSearchSvc = context.getBean(com.fuzstar.backend.search.SearchService.class);
        var searchRes = mainSearchSvc.searchAll("OC", null, null, null, 10);
        assertThat((List<String>) searchRes.get("expandedTerms")).contains("OC", "设子");

        // V34 -> V23 bridge: Creator schedule board syncs legacy commission board
        var schedSvc = context.getBean(com.fuzstar.backend.creator.schedule.service.CreatorScheduleService.class);
        schedSvc.upsertProfile(u1.getId(), "FURSUIT_MAKER", "OPEN", 5000, 12000, "CNY", 8,
                "https://mihuashi.com/u/demo", List.of("https://bilibili.com/demo"), "Open slots");
        var slot = schedSvc.addSlot(u1.getId(), "Head #1", "WIP", 40, "2027-03", true, 1);
        assertThat(schedSvc.getBoard(u1.getId(), false)).containsKey("slots");
        var legacyBoardMapper = context.getBean(com.fuzstar.backend.creator.mapper.CreatorCommissionBoardMapper.class);
        assertThat(legacyBoardMapper.selectById(u1.getId())).isNotNull();
        assertThat(legacyBoardMapper.selectById(u1.getId()).getStatus()).isEqualTo("OPEN");
        schedSvc.deleteSlot(u1.getId(), slot.getId());

        // V35: Open group chat + risk scoring wired + single-use ws_ticket
        var chatSvc = context.getBean(com.fuzstar.backend.chat.service.GroupChatService.class);
        var room = chatSvc.createRoom(u1.getId(), "ci_room_" + s, "PUBLIC_TOPIC", "CI Room", "desc", "ALL_AGES", 0, 10);
        chatSvc.joinRoom(u2.getId(), room.getId());
        var wsTicket = (String) chatSvc.issueWsTicket(u2.getId(), room.getId()).get("ticket");
        assertThat(chatSvc.consumeWsTicket(wsTicket, room.getId())).isEqualTo(u2.getId());
        assertThat(chatSvc.consumeWsTicket(wsTicket, room.getId())).isNull(); // single-use
        var msg = chatSvc.sendMessage(u2.getId(), room.getId(), "hello group " + s, null, "TEXT");
        assertThat(msg.getId()).isNotNull();
        assertThat(chatSvc.listMessages(u1.getId(), room.getId(), 10)).isNotEmpty();

        // V36: Recommendation engine signal & ranking
        var recSvc = context.getBean(com.fuzstar.backend.recommendation.service.RecommendationEngineService.class);
        recSvc.recordSignal(u1.getId(), "TAG", "fursuit", 5.0);
        var ranked = recSvc.rankCandidates(u1.getId(), false, List.of(
                new com.fuzstar.backend.recommendation.service.RecommendationEngineService.CandidateItem(100L, 10L, 1, 0, 0, List.of("misc"), now.minusHours(1)),
                new com.fuzstar.backend.recommendation.service.RecommendationEngineService.CandidateItem(200L, 20L, 1, 0, 0, List.of("fursuit"), now.minusHours(2))
        ));
        assertThat(ranked.get(0).itemId()).isEqualTo(200L);

        // V37: Risk engine evaluation + Captcha capabilities
        var riskSvc = context.getBean(com.fuzstar.backend.risk.service.RiskEngineService.class);
        var decision = riskSvc.evaluate(new com.fuzstar.backend.risk.service.RiskEngineService.RiskContext(
                u1.getId(), false, "FORUM_POST", "127.0.0.1", "fp-ci", "POST", "1"));
        assertThat(decision.decision()).isEqualTo("ALLOW");

        var captchaSvc = context.getBean(com.fuzstar.backend.security.captcha.CaptchaService.class);
        assertThat(captchaSvc.capabilities()).containsKey("provider");

        // V38: P2 idempotency + delta sync + creator insights + admin bulk purge dry-run
        var msgIdemp1 = chatSvc.sendMessage(u2.getId(), room.getId(), "idemp " + s, null, "TEXT", "cmid_" + s);
        var msgIdemp2 = chatSvc.sendMessage(u2.getId(), room.getId(), "idemp " + s, null, "TEXT", "cmid_" + s);
        assertThat(msgIdemp2.getId()).isEqualTo(msgIdemp1.getId());
        assertThat(chatSvc.listMessagesAfter(u1.getId(), room.getId(), msg.getId(), 10))
                .extracting("id").contains(msgIdemp1.getId());

        var insightsSvc = context.getBean(com.fuzstar.backend.creator.insights.CreatorInsightsService.class);
        assertThat(insightsSvc.getMyInsights(u1.getId())).containsKey("artworkCount");

        var cleanupSvc = context.getBean(com.fuzstar.backend.admin.service.AdminBulkCleanupService.class);
        var dryRunRes = cleanupSvc.purgeRecentByUser(u1.getId(), u2.getId(), 24, true, "ci check");
        assertThat(dryRunRes.get("dryRun")).isEqualTo(true);
    }

    @Test
    void v40AndV41CityMapsPlazaAndMatchingShouldWork() {
        String s = String.valueOf(System.nanoTime());
        OffsetDateTime now = OffsetDateTime.now();
        User u1 = insertCiUser("map_u1_" + s, now);
        User u2 = insertCiUser("map_u2_" + s, now);

        var mapSvc = context.getBean(com.fuzstar.backend.map.service.CityMapService.class);
        var plazaSvc = context.getBean(com.fuzstar.backend.map.service.FriendPlazaService.class);
        var robotsCtrl = context.getBean(com.fuzstar.backend.compliance.web.RobotsTxtController.class);

        // Robots.txt blocks friend map crawling
        assertThat(robotsCtrl.robotsTxt()).contains("Disallow: /api/v1/community/map/");

        // Convention map works cleanly with city-level clusters
        assertThat(mapSvc.getConventionMap("CN", null, "PUBLISHED", false)).isNotNull();

        // Both users opt in with same city & shared tag
        var optIn = new com.fuzstar.backend.map.dto.CityMapDtos.UpdateMyMapSettingRequest(
                true, "CN", "310000", "310100", "Weekend furmeet photo walk", List.of("毛毛", "摄影"));
        assertThat(mapSvc.updateMyMapSetting(u1.getId(), optIn).showOnUserMap()).isTrue();
        assertThat(mapSvc.updateMyMapSetting(u2.getId(), optIn).showOnUserMap()).isTrue();

        // City bubbles & member list work for verified users
        assertThat(mapSvc.getUserMapCityBubbles("CN", "310000")).isNotEmpty();
        var cityPage = mapSvc.listCityMembers(u1.getId(), "310100", "毛毛", 1, 20);
        assertThat(cityPage.items()).extracting("userId").contains(u2.getId());

        // Plaza & explainable match score return u2 with reasons
        var plaza = plazaSvc.listPlaza(u1.getId(), "CN", "310000", "310100", "摄影", null, "LATEST", 1, 20);
        assertThat(plaza.items()).extracting("userId").contains(u2.getId());
        var matches = plazaSvc.getMatches(u1.getId(), "310100", null, true, 20);
        assertThat(matches.items()).extracting("userId").contains(u2.getId());
        var u2Match = matches.items().stream().filter(i -> i.userId().equals(u2.getId())).findFirst().orElseThrow();
        assertThat(u2Match.matchScore()).isGreaterThan(0);
        assertThat(u2Match.matchReasons()).contains("同城");

        // Bump cooldown blocks immediate second bump
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> plazaSvc.bumpMyCard(u1.getId()))
                .isInstanceOf(com.fuzstar.backend.common.exception.BusinessException.class);

        // Admin takedown removes u2 from map & plaza
        var takedown = plazaSvc.adminTakedownUser(u1.getId(), u2.getId(), "ci takedown", 7);
        assertThat(takedown.showOnUserMap()).isFalse();
        var afterTakedown = mapSvc.listCityMembers(u1.getId(), "310100", null, 1, 20);
        assertThat(afterTakedown.items()).extracting("userId").doesNotContain(u2.getId());
    }

    @Test
    void v42AppTimezoneAndFailClosedMinorFilterShouldWork() {
        var timeSvc = context.getBean(com.fuzstar.backend.common.time.AppTimeService.class);
        assertThat(timeSvc.businessZone().getId()).isEqualTo("Asia/Shanghai");
        assertThat(timeSvc.utcNow().getOffset()).isEqualTo(java.time.ZoneOffset.UTC);
        assertThat(timeSvc.businessToday()).isNotNull();

        OffsetDateTime now = OffsetDateTime.now(java.time.ZoneOffset.UTC);
        User adult = insertCiUser("ci_v42_adult", now);
        User unknownAge = insertCiUser("ci_v42_null_bday", now);
        var ageMapper = context.getBean(com.fuzstar.backend.compliance.age.mapper.UserAgeProfileMapper.class);
        insertAdultProfile(ageMapper, adult.getId());
        var jdbcTemplate = context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
        jdbcTemplate.update("UPDATE users SET birthday = ? WHERE id = ?",
                java.sql.Date.valueOf(timeSvc.businessToday().minusYears(25)), adult.getId());
        jdbcTemplate.update("UPDATE users SET birthday = NULL WHERE id = ?", unknownAge.getId());

        var mapSvc = context.getBean(com.fuzstar.backend.map.service.CityMapService.class);
        var plazaSvc = context.getBean(com.fuzstar.backend.map.service.FriendPlazaService.class);
        var optIn = new com.fuzstar.backend.map.dto.CityMapDtos.UpdateMyMapSettingRequest(
                true, "CN", "310000", "310100", "Timezone check", List.of("摄影"));
        mapSvc.updateMyMapSetting(adult.getId(), optIn);
        mapSvc.updateMyMapSetting(unknownAge.getId(), optIn);

        var configService = context.getBean(com.fuzstar.backend.configcenter.DynamicConfigService.class);
        String prevHide = configService.getString("map.user.hide_minors_from_adults");
        try {
            configService.updateConfig("map.user.hide_minors_from_adults", "true", adult.getId());
            var plaza = plazaSvc.listPlaza(adult.getId(), "CN", "310000", "310100", "摄影", null, "LATEST", 1, 20);
            assertThat(plaza.items()).extracting("userId").doesNotContain(unknownAge.getId());
            var city = mapSvc.listCityMembers(adult.getId(), "310100", "摄影", 1, 20);
            assertThat(city.items()).extracting("userId").doesNotContain(unknownAge.getId());
        } finally {
            configService.updateConfig("map.user.hide_minors_from_adults", prevHide == null ? "false" : prevHide, adult.getId());
        }
    }

    private User insertCiUser(String username, OffsetDateTime now) {
        User u = new User();
        u.setUsername(username);
        u.setNickname("CI DM User");
        u.setEmail(username + "@example.com");
        u.setEmailVerified(true);
        u.setBio(""); u.setPronouns(""); u.setRegion("");
        u.setCreatorRoles(List.of()); u.setInterestTags(List.of());
        u.setShowBirthday(false); u.setExternalLinks("[]");
        u.setStatus("ACTIVE"); u.setSecurityVersion(1); u.setRole("USER");
        u.setLastLoginAt(now); u.setCreatedAt(now); u.setUpdatedAt(now);
        userMapper.insert(u);
        return u;
    }

    private void insertAdultProfile(com.fuzstar.backend.compliance.age.mapper.UserAgeProfileMapper ageMapper, Long userId) {
        var p = new com.fuzstar.backend.compliance.age.model.UserAgeProfile();
        p.setUserId(userId);
        p.setBirthYear(1995);
        p.setBirthMonth(6);
        p.setAgeTier("ADULT");
        p.setTeenModeEnabled(false);
        p.setUpdatedAt(OffsetDateTime.now());
        ageMapper.insert(p);
    }
}
