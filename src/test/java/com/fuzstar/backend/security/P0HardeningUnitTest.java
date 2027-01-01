package com.fuzstar.backend.security;

import com.fuzstar.backend.chat.mapper.ChatMessageMapper;
import com.fuzstar.backend.chat.mapper.ChatRoomMapper;
import com.fuzstar.backend.chat.mapper.ChatRoomMemberMapper;
import com.fuzstar.backend.chat.model.ChatRoom;
import com.fuzstar.backend.chat.model.ChatRoomMember;
import com.fuzstar.backend.chat.service.ChatRealtimeHub;
import com.fuzstar.backend.chat.service.GroupChatService;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.mq.KafkaMessageQueueGateway;
import com.fuzstar.backend.common.mq.RabbitMqMessageQueueGateway;
import com.fuzstar.backend.common.mq.RocketMqMessageQueueGateway;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.compliance.age.service.MinorProtectionService;
import com.fuzstar.backend.compliance.kyc.mapper.KycVerificationSessionMapper;
import com.fuzstar.backend.compliance.kyc.mapper.UserKycProfileMapper;
import com.fuzstar.backend.compliance.kyc.model.KycVerificationSession;
import com.fuzstar.backend.compliance.kyc.model.UserKycProfile;
import com.fuzstar.backend.compliance.kyc.service.KycVerificationService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.risk.service.RiskEngineService;
import com.fuzstar.backend.risk.service.RiskEngineService.RiskDecision;
import com.fuzstar.backend.risk.web.HighRiskEntryGuardInterceptor;
import com.fuzstar.backend.search.ElasticsearchSearchGateway;
import com.fuzstar.backend.search.PostgresSearchGateway;
import com.fuzstar.backend.security.captcha.CaptchaService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class P0HardeningUnitTest {

    @Test
    void unwiredMqAdaptersMustRefuseSilentDropAndEsGatewayMustFallbackToPostgres() {
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getString("mq.kafka.bootstrap_servers")).thenReturn("localhost:9092");
        when(cfg.getString("mq.rabbitmq.uri")).thenReturn("amqp://localhost");
        when(cfg.getString("mq.rocketmq.namesrv_addr")).thenReturn("localhost:9876");

        KafkaMessageQueueGateway kafka = new KafkaMessageQueueGateway(cfg);
        RabbitMqMessageQueueGateway rabbit = new RabbitMqMessageQueueGateway(cfg);
        RocketMqMessageQueueGateway rocket = new RocketMqMessageQueueGateway(cfg);

        assertThatThrownBy(() -> kafka.publish("t", "k", "{}"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> rabbit.publish("t", "k", "{}"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> rocket.publish("t", "k", "{}"))
                .isInstanceOf(UnsupportedOperationException.class);

        PostgresSearchGateway pg = mock(PostgresSearchGateway.class);
        Fursona sona = new Fursona();
        sona.setId(77L);
        when(pg.searchFursonas("fox", null, 10)).thenReturn(List.of(sona));
        ElasticsearchSearchGateway es = new ElasticsearchSearchGateway();
        ReflectionTestUtils.setField(es, "postgresFallback", pg);
        assertThat(es.searchFursonas("fox", null, 10)).containsExactly(sona);
    }

    @Test
    void kycCompleteSessionAndSceneGuardShouldEnforceStrongIdentity() {
        UserKycProfileMapper profileMapper = mock(UserKycProfileMapper.class);
        KycVerificationSessionMapper sessionMapper = mock(KycVerificationSessionMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        when(cfg.getString("kyc.provider", "TENCENT_CLOUD")).thenReturn("MOCK");
        when(cfg.getString("kyc.required_scenes", "[]")).thenReturn("[\"CREATE_GROUP_CHAT\"]");
        when(cfg.getInt("kyc.max_accounts_per_identity", 1)).thenReturn(1);
        when(cfg.getInt("kyc.validity_days", 365)).thenReturn(365);

        KycVerificationService svc = new KycVerificationService(
                profileMapper, sessionMapper, cfg, JsonMapper.builder().build());

        // Unverified user blocked on required scene
        assertThatThrownBy(() -> svc.requireKycForScene(10L, "CREATE_GROUP_CHAT"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        // Complete MOCK session
        KycVerificationSession sess = new KycVerificationSession();
        sess.setId(1L);
        sess.setUserId(10L);
        sess.setProvider("MOCK");
        sess.setBizToken("kyc_mock_1");
        sess.setStatus("PENDING");
        sess.setExpiresAt(OffsetDateTime.now().plusMinutes(10));
        when(sessionMapper.selectOne(any())).thenReturn(sess);
        when(profileMapper.selectCount(any())).thenReturn(0L);

        // Cross-user completion rejected
        assertThatThrownBy(() -> svc.completeSession(99L, "kyc_mock_1"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        UserKycProfile verified = svc.completeSession(10L, "kyc_mock_1");
        assertThat(verified.getStatus()).isEqualTo("VERIFIED");
        assertThat(verified.getSubjectHash()).isNotBlank();
    }

    @Test
    @SuppressWarnings("unchecked")
    void groupChatShouldEnforceMinorIsolationPrivateInviteAndLinkPolicy() {
        ChatRoomMapper roomMapper = mock(ChatRoomMapper.class);
        ChatRoomMemberMapper memberMapper = mock(ChatRoomMemberMapper.class);
        ChatMessageMapper messageMapper = mock(ChatMessageMapper.class);
        ChatRealtimeHub hub = mock(ChatRealtimeHub.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valOps);
        when(cfg.getBoolean("feature.group_chat.enabled", true)).thenReturn(true);
        when(cfg.getString("chat.minor_isolation_mode", "STRICT_BLOCK")).thenReturn("STRICT_BLOCK");
        when(cfg.getInt("chat.message.max_length", 1000)).thenReturn(1000);

        MinorProtectionService minorSvc = mock(MinorProtectionService.class);
        when(minorSvc.getEffectiveTier(1L)).thenReturn("ADULT");
        when(minorSvc.getEffectiveTier(2L)).thenReturn("MINOR");

        GroupChatService chatSvc = new GroupChatService(roomMapper, memberMapper, messageMapper, hub, cfg, redis);
        ReflectionTestUtils.setField(chatSvc, "minorProtectionService", minorSvc);

        // 1. Private invite room blocks uninvited direct join
        ChatRoom priv = new ChatRoom();
        priv.setId(100L);
        priv.setOwnerId(1L);
        priv.setRoomType("PRIVATE_INVITE");
        priv.setMinAgePolicy("ADULT_ONLY");
        priv.setStatus("ACTIVE");
        priv.setMaxMembers(20);
        when(roomMapper.selectById(100L)).thenReturn(priv);
        assertThatThrownBy(() -> chatSvc.joinRoom(3L, 100L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        // 2. Public adult-owned room blocks minor join under STRICT_BLOCK
        ChatRoom pub = new ChatRoom();
        pub.setId(101L);
        pub.setOwnerId(1L);
        pub.setRoomType("PUBLIC_TOPIC");
        pub.setMinAgePolicy("STRICT_SEPARATED");
        pub.setAllowLinks(false);
        pub.setStatus("ACTIVE");
        pub.setMaxMembers(20);
        when(roomMapper.selectById(101L)).thenReturn(pub);
        assertThatThrownBy(() -> chatSvc.joinRoom(2L, 101L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.AGE_RESTRICTED);

        // 3. allowLinks=false blocks URLs in chat messages
        ChatRoomMember ownerMember = new ChatRoomMember();
        ownerMember.setRoomId(101L);
        ownerMember.setUserId(1L);
        ownerMember.setRole("OWNER");
        when(memberMapper.selectOne(any())).thenReturn(ownerMember);
        assertThatThrownBy(() -> chatSvc.sendMessage(1L, 101L, "visit https://evil.example.com now", null, "TEXT"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void highRiskEntryGuardShouldBlockAndChallengeWithCaptcha() {
        RiskEngineService riskSvc = mock(RiskEngineService.class);
        CaptchaService captchaSvc = mock(CaptchaService.class);
        ClientIpResolver ipResolver = mock(ClientIpResolver.class);
        when(ipResolver.resolve(any())).thenReturn("127.0.0.1");

        HighRiskEntryGuardInterceptor interceptor = new HighRiskEntryGuardInterceptor(riskSvc, captchaSvc, ipResolver);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        MockHttpServletResponse resp = new MockHttpServletResponse();

        // BLOCK decision rejects immediately with 429 RATE_LIMITED
        when(riskSvc.evaluate(any())).thenReturn(new RiskDecision(95, "BLOCK", "ENFORCE", List.of("USER_BLACKLIST")));
        assertThatThrownBy(() -> interceptor.preHandle(req, resp, new Object()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RATE_LIMITED);

        // CHALLENGE decision requires passing captcha
        when(riskSvc.evaluate(any())).thenReturn(new RiskDecision(55, "CHALLENGE", "ENFORCE", List.of("LOGIN_BRUTE_FORCE")));
        when(captchaSvc.verifyIfRequired(any(), any(), any(), any(Boolean.class)))
                .thenReturn(new CaptchaService.CaptchaResult(false, "MOCK", "missing_token"));
        assertThatThrownBy(() -> interceptor.preHandle(req, resp, new Object()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }
}
