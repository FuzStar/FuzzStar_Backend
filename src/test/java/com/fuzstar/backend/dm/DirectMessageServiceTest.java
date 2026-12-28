package com.fuzstar.backend.dm;

import com.fuzstar.backend.common.api.CursorPage;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.compliance.age.model.UserAgeProfile;
import com.fuzstar.backend.compliance.age.service.MinorProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.dm.mapper.DmConversationHideMapper;
import com.fuzstar.backend.dm.mapper.DmConversationMapper;
import com.fuzstar.backend.dm.mapper.DmMessageMapper;
import com.fuzstar.backend.dm.model.DmConversation;
import com.fuzstar.backend.dm.model.DmMessage;
import com.fuzstar.backend.dm.model.DmViews;
import com.fuzstar.backend.dm.service.DirectMessageService;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DirectMessageServiceTest {

    private DmConversationMapper conversationMapper;
    private DmMessageMapper messageMapper;
    private DmConversationHideMapper hideMapper;
    private DynamicConfigService configService;
    private AbacPolicyEngine abac;
    private MinorProtectionService minorProtectionService;
    private SensitiveWordSafetyAdapter safety;
    private AuditLogService auditLogService;
    private NotificationService notificationService;
    private ReportMapper reportMapper;
    private ApplicationEventPublisher eventPublisher;
    private DirectMessageService service;

    @BeforeEach
    void setUp() {
        conversationMapper = mock(DmConversationMapper.class);
        messageMapper = mock(DmMessageMapper.class);
        hideMapper = mock(DmConversationHideMapper.class);
        configService = mock(DynamicConfigService.class);
        abac = mock(AbacPolicyEngine.class);
        minorProtectionService = mock(MinorProtectionService.class);
        safety = mock(SensitiveWordSafetyAdapter.class);
        auditLogService = mock(AuditLogService.class);
        notificationService = mock(NotificationService.class);
        reportMapper = mock(ReportMapper.class);
        eventPublisher = mock(ApplicationEventPublisher.class);

        when(configService.getBoolean("feature.dm.enabled")).thenReturn(true);
        when(configService.getInt("dm.lead.max_length")).thenReturn(200);
        when(configService.getInt("dm.message.max_length")).thenReturn(2000);
        when(configService.getInt("dm.lead.daily_limit_per_user")).thenReturn(20);
        when(configService.getInt("dm.recall.window_seconds")).thenReturn(120);
        when(configService.getBoolean("dm.intro.forbid_urls")).thenReturn(true);
        when(configService.getBoolean("dm.minor.allow_adult_minor")).thenReturn(false);
        when(configService.getBoolean("dm.minor.allow_minor_minor")).thenReturn(false);
        when(configService.getBoolean("dm.minor.unlock_on_follow_back")).thenReturn(false);
        when(configService.getBoolean("dm.notification.fold_pending_lead")).thenReturn(true);

        when(minorProtectionService.getEffectiveTier(anyLong())).thenReturn("ADULT");
        when(safety.sanitizePlainText(anyString())).thenAnswer(i -> i.getArgument(0));
        when(safety.checkText(anyString())).thenReturn(ContentSafetyGateway.SafetyCheckResult.pass());
        when(conversationMapper.countLeadsSince(anyLong(), any())).thenReturn(0L);
        when(conversationMapper.findPair(anyLong(), anyLong())).thenReturn(null);
        when(conversationMapper.unlockOptimistic(anyLong(), anyInt(), anyString())).thenReturn(1);

        PiiProtectionService pii = new PiiProtectionService("unit-test-secret", "");
        service = new DirectMessageService(conversationMapper, messageMapper, hideMapper, configService,
                abac, minorProtectionService, safety, pii, auditLogService, notificationService,
                reportMapper, eventPublisher);
    }

    private void assertErrorCode(Runnable r, ErrorCode expected) {
        assertThatThrownBy(r::run).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(expected);
    }

    @Test
    void sendLeadShouldRejectWhenFeatureDisabled() {
        when(configService.getBoolean("feature.dm.enabled")).thenReturn(false);
        assertErrorCode(() -> service.sendLead(1L, 2L, "hello"), ErrorCode.FEATURE_DISABLED);
    }

    @Test
    void sendLeadShouldEnforcePlainTextOnly() {
        assertErrorCode(() -> service.sendLead(1L, 2L, "   "), ErrorCode.VALIDATION_FAILED);
        assertErrorCode(() -> service.sendLead(1L, 2L, "a".repeat(201)), ErrorCode.VALIDATION_FAILED);
        assertErrorCode(() -> service.sendLead(1L, 2L, "visit https://evil.example.com"), ErrorCode.VALIDATION_FAILED);
        assertErrorCode(() -> service.sendLead(1L, 2L, "hi @alice"), ErrorCode.VALIDATION_FAILED);
        assertErrorCode(() -> service.sendLead(1L, 2L, "![img](x)"), ErrorCode.VALIDATION_FAILED);
        when(safety.sanitizePlainText(anyString())).thenReturn("clean");
        assertErrorCode(() -> service.sendLead(1L, 2L, "<b>html</b>"), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void sendLeadShouldBlockContentSafetyHits() {
        when(safety.checkText(anyString())).thenReturn(ContentSafetyGateway.SafetyCheckResult.block("hit"));
        assertErrorCode(() -> service.sendLead(1L, 2L, "bad word"), ErrorCode.CONTENT_BLOCKED);
    }

    @Test
    void sendLeadShouldHardBlockAdultMinorAndUnknownAge() {
        when(minorProtectionService.getEffectiveTier(2L)).thenReturn("MINOR");
        assertErrorCode(() -> service.sendLead(1L, 2L, "hello"), ErrorCode.AGE_RESTRICTED);
        when(minorProtectionService.getEffectiveTier(2L)).thenReturn("UNKNOWN");
        assertErrorCode(() -> service.sendLead(1L, 2L, "hello"), ErrorCode.AGE_RESTRICTED);
        UserAgeProfile teen = new UserAgeProfile();
        teen.setTeenModeEnabled(true);
        when(minorProtectionService.getProfile(2L)).thenReturn(teen);
        assertErrorCode(() -> service.sendLead(1L, 2L, "hello"), ErrorCode.AGE_RESTRICTED);
    }

    @Test
    void sendLeadShouldEnforceBlockDailyCapAndPermanentDedup() {
        doThrow(new BusinessException(ErrorCode.FORBIDDEN, "blocked"))
                .when(abac).assertNotBlocked(1L, 2L);
        assertErrorCode(() -> service.sendLead(1L, 2L, "hello"), ErrorCode.FORBIDDEN);
        reset(abac);

        when(conversationMapper.countLeadsSince(eq(1L), any())).thenReturn(20L);
        assertErrorCode(() -> service.sendLead(1L, 2L, "hello"), ErrorCode.RATE_LIMITED);
        when(conversationMapper.countLeadsSince(eq(1L), any())).thenReturn(0L);

        DmConversation existing = new DmConversation();
        existing.setId(9L);
        when(conversationMapper.findPair(1L, 2L)).thenReturn(existing);
        assertErrorCode(() -> service.sendLead(1L, 2L, "hello"), ErrorCode.CONFLICT);
        when(conversationMapper.findPair(1L, 2L)).thenReturn(null);
        doThrow(new DuplicateKeyException("uq_dm_pair")).when(conversationMapper).insert(any(DmConversation.class));
        assertErrorCode(() -> service.sendLead(1L, 2L, "hello"), ErrorCode.CONFLICT);
    }

    @Test
    void sendLeadShouldCreatePendingConversationWithEncryptedBody() {
        when(conversationMapper.insert(any(DmConversation.class))).thenAnswer(i -> {
            DmConversation c = i.getArgument(0);
            c.setId(100L);
            return 1;
        });
        when(messageMapper.insert(any(DmMessage.class))).thenAnswer(i -> {
            DmMessage m = i.getArgument(0);
            m.setId(200L);
            return 1;
        });

        DmViews.ConversationView view = service.sendLead(1L, 2L, "hello there");
        assertThat(view.id()).isEqualTo(100L);
        assertThat(view.state()).isEqualTo("PENDING");
        assertThat(view.otherUserId()).isEqualTo(2L);
        assertThat(view.sentByMe()).isTrue();

        org.mockito.ArgumentCaptor<DmMessage> captor = org.mockito.ArgumentCaptor.forClass(DmMessage.class);
        verify(messageMapper).insert(captor.capture());
        assertThat(captor.getValue().getKind()).isEqualTo("INTRO");
        assertThat(captor.getValue().getBodyEncrypted()).doesNotContain("hello there");
        verify(eventPublisher, never()).publishEvent(any(DirectMessageService.DmNotificationEvent.class));
    }

    @Test
    void pendingConversationShouldOnlyAllowRecipientReplyToUnlock() {
        DmConversation conv = new DmConversation();
        conv.setId(100L);
        conv.setUserAId(1L);
        conv.setUserBId(2L);
        conv.setState("PENDING");
        conv.setIntroSenderId(1L);
        conv.setIntroMessageId(200L);
        conv.setVersion(0);
        when(conversationMapper.findById(100L)).thenReturn(conv);

        assertErrorCode(() -> service.sendMessage(1L, 100L, "second message"), ErrorCode.CONFLICT);
        assertErrorCode(() -> service.sendMessage(3L, 100L, "intruder"), ErrorCode.FORBIDDEN);

        DmViews.MessageView reply = service.sendMessage(2L, 100L, "sure, let's talk");
        assertThat(reply.body()).isEqualTo("sure, let's talk");
        verify(conversationMapper).unlockOptimistic(100L, 0, "REPLY");
        verify(eventPublisher).publishEvent(any(DirectMessageService.DmNotificationEvent.class));
        verify(auditLogService).record(eq(2L), eq("DM_UNLOCKED_BY_REPLY"), eq("DM_CONVERSATION"), eq(100L), anyMap());
    }

    @Test
    void unlockOptimisticFailureShouldSurfaceConflict() {
        DmConversation conv = new DmConversation();
        conv.setId(100L);
        conv.setUserAId(1L);
        conv.setUserBId(2L);
        conv.setState("PENDING");
        conv.setIntroSenderId(1L);
        conv.setVersion(0);
        when(conversationMapper.findById(100L)).thenReturn(conv);
        when(conversationMapper.unlockOptimistic(anyLong(), anyInt(), anyString())).thenReturn(0);
        assertErrorCode(() -> service.sendMessage(2L, 100L, "hi"), ErrorCode.CONFLICT);
    }

    @Test
    void onFollowBackShouldUnlockOnlyEligiblePendingConversation() {
        DmConversation conv = new DmConversation();
        conv.setId(100L);
        conv.setUserAId(1L);
        conv.setUserBId(2L);
        conv.setState("PENDING");
        conv.setIntroSenderId(1L);
        conv.setIntroMessageId(200L);
        conv.setVersion(0);
        when(conversationMapper.findPair(2L, 1L)).thenReturn(conv);

        service.onFollowBack(2L, 1L);
        verify(conversationMapper).unlockOptimistic(100L, 0, "FOLLOW_BACK");

        reset(conversationMapper);
        when(conversationMapper.findPair(2L, 1L)).thenReturn(conv);
        when(minorProtectionService.getEffectiveTier(2L)).thenReturn("MINOR");
        service.onFollowBack(2L, 1L);
        verify(conversationMapper, never()).unlockOptimistic(anyLong(), anyInt(), anyString());
    }

    @Test
    void recallShouldEnforceWindowAndOwnership() {
        DmConversation conv = new DmConversation();
        conv.setId(100L);
        conv.setUserAId(1L);
        conv.setUserBId(2L);
        conv.setState("UNLOCKED");
        when(conversationMapper.findById(100L)).thenReturn(conv);

        DmMessage msg = new DmMessage();
        msg.setId(300L);
        msg.setConversationId(100L);
        msg.setSenderId(1L);
        msg.setCreatedAt(OffsetDateTime.now().minusSeconds(30));
        when(messageMapper.findById(300L)).thenReturn(msg);
        when(messageMapper.recall(eq(300L), eq(1L), any())).thenReturn(1);

        service.deleteMessage(1L, 100L, 300L);
        verify(messageMapper).recall(eq(300L), eq(1L), any());

        msg.setCreatedAt(OffsetDateTime.now().minusSeconds(600));
        assertErrorCode(() -> service.deleteMessage(1L, 100L, 300L), ErrorCode.FORBIDDEN);
    }

    @Test
    void listMessagesShouldHideDeletedStatusesAndAdvanceReadWatermark() {
        DmConversation conv = new DmConversation();
        conv.setId(100L);
        conv.setUserAId(1L);
        conv.setUserBId(2L);
        conv.setState("UNLOCKED");
        when(conversationMapper.findById(100L)).thenReturn(conv);

        PiiProtectionService pii = new PiiProtectionService("unit-test-secret", "");
        DmMessage m1 = new DmMessage();
        m1.setId(10L); m1.setConversationId(100L); m1.setSenderId(2L);
        m1.setKind("TEXT"); m1.setStatus("NORMAL"); m1.setBodyEncrypted(pii.encrypt("hello"));
        m1.setCreatedAt(OffsetDateTime.now());
        DmMessage m2 = new DmMessage();
        m2.setId(9L); m2.setConversationId(100L); m2.setSenderId(1L);
        m2.setKind("TEXT"); m2.setStatus("RECALLED"); m2.setBodyEncrypted(pii.encrypt("gone"));
        when(messageMapper.listBefore(100L, Long.MAX_VALUE, 51)).thenReturn(List.of(m1, m2));

        CursorPage<DmViews.MessageView> page = service.listMessages(1L, 100L, null, 50);
        assertThat(page.items()).hasSize(2);
        assertThat(page.items().get(0).body()).isEqualTo("hello");
        assertThat(page.items().get(1).body()).isEmpty();
        verify(hideMapper).upsert(1L, 100L, 10L);
        verify(messageMapper).markRead(10L);
    }

    @Test
    void reportMessageShouldRequireParticipation() {
        DmMessage msg = new DmMessage();
        msg.setId(300L);
        msg.setConversationId(100L);
        when(messageMapper.findById(300L)).thenReturn(msg);
        DmConversation conv = new DmConversation();
        conv.setId(100L);
        conv.setUserAId(1L);
        conv.setUserBId(2L);
        when(conversationMapper.findById(100L)).thenReturn(conv);

        assertErrorCode(() -> service.reportMessage(3L, 300L, "HARASSMENT", ""), ErrorCode.FORBIDDEN);
        service.reportMessage(2L, 300L, "HARASSMENT", "spam");
        verify(reportMapper).insert(any(com.fuzstar.backend.moderation.model.Report.class));
        verify(auditLogService).record(eq(2L), eq("DM_MESSAGE_REPORTED"), eq("DM_MESSAGE"), eq(300L), anyMap());
    }
}
