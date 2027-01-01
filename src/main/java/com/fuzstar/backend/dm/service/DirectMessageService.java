package com.fuzstar.backend.dm.service;

import com.fuzstar.backend.common.api.CursorPage;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.compliance.age.service.MinorProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.dm.enhanced.DmEnhancedService;
import com.fuzstar.backend.dm.enhanced.DmSseHub;
import com.fuzstar.backend.dm.mapper.DmConversationHideMapper;
import com.fuzstar.backend.dm.mapper.DmConversationMapper;
import com.fuzstar.backend.dm.mapper.DmMessageMapper;
import com.fuzstar.backend.dm.model.DmConversation;
import com.fuzstar.backend.dm.model.DmConversationHide;
import com.fuzstar.backend.dm.model.DmMessage;
import com.fuzstar.backend.dm.model.DmViews;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.mapper.ReportMapper;
import com.fuzstar.backend.moderation.model.Report;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.service.NotificationService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class DirectMessageService {

    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?i)(https?://|www\\.|\\b[a-z0-9-]+\\.(com|cn|net|org|io|co|app|link|xyz|top|me|tv|cc|gg|dev|edu|gov)\\b)");
    private static final Pattern RICH_MARKER_PATTERN = Pattern.compile("(?i)(!\\[|<img|<a\\b|data:|file://|\\[[^\\]]*\\]\\()");

    private final DmConversationMapper conversationMapper;
    private final DmMessageMapper messageMapper;
    private final DmConversationHideMapper hideMapper;
    private final DynamicConfigService configService;
    private final AbacPolicyEngine abac;
    private final MinorProtectionService minorProtectionService;
    private final SensitiveWordSafetyAdapter safety;
    private final PiiProtectionService piiProtectionService;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;
    private final ReportMapper reportMapper;
    private final ApplicationEventPublisher eventPublisher;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private UserMapper userMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DmEnhancedService dmEnhancedService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DmSseHub dmSseHub;

    public DirectMessageService(DmConversationMapper conversationMapper,
                                DmMessageMapper messageMapper,
                                DmConversationHideMapper hideMapper,
                                DynamicConfigService configService,
                                AbacPolicyEngine abac,
                                MinorProtectionService minorProtectionService,
                                SensitiveWordSafetyAdapter safety,
                                PiiProtectionService piiProtectionService,
                                AuditLogService auditLogService,
                                NotificationService notificationService,
                                ReportMapper reportMapper,
                                ApplicationEventPublisher eventPublisher) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.hideMapper = hideMapper;
        this.configService = configService;
        this.abac = abac;
        this.minorProtectionService = minorProtectionService;
        this.safety = safety;
        this.piiProtectionService = piiProtectionService;
        this.auditLogService = auditLogService;
        this.notificationService = notificationService;
        this.reportMapper = reportMapper;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public DmViews.ConversationView sendLead(Long senderId, Long targetId, String rawBody) {
        return sendLead(senderId, targetId, rawBody, null, null);
    }

    @Transactional
    public DmViews.ConversationView sendLead(Long senderId, Long targetId, String rawBody,
                                             String cardType, Long cardRefId) {
        requireEnabled();
        if (senderId.equals(targetId)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Cannot send an icebreaker to yourself");
        }
        validateBody(rawBody, configService.getInt("dm.lead.max_length"), true);
        String normCardType = validateOptionalCard(cardType, cardRefId);
        assertDmAllowed(senderId, targetId);
        abac.assertNotBlocked(senderId, targetId);

        OffsetDateTime now = OffsetDateTime.now();
        if (conversationMapper.countLeadsSince(senderId, now.minusHours(24))
                >= configService.getInt("dm.lead.daily_limit_per_user")) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Daily icebreaker limit reached");
        }
        if (conversationMapper.findPair(senderId, targetId) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "An icebreaker has already been sent to this user");
        }

        DmConversation conv = new DmConversation();
        long low = Math.min(senderId, targetId);
        long high = Math.max(senderId, targetId);
        conv.setUserAId(low);
        conv.setUserBId(high);
        conv.setState("PENDING");
        conv.setIntroSenderId(senderId);
        conv.setLastMessageAt(now);
        conv.setCreatedAt(now);
        conv.setUpdatedAt(now);
        try {
            conversationMapper.insert(conv);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.CONFLICT, "An icebreaker has already been sent to this user");
        }

        DmMessage intro = insertMessage(conv.getId(), senderId, "INTRO", rawBody, normCardType, cardRefId, now);
        conv.setIntroMessageId(intro.getId());
        conversationMapper.updateById(conv);
        Map<String, Object> leadAudit = new java.util.LinkedHashMap<>();
        leadAudit.put("from", senderId);
        leadAudit.put("to", targetId);
        if (normCardType != null) {
            leadAudit.put("cardType", normCardType);
            leadAudit.put("cardRefId", cardRefId);
        }
        auditLogService.record(senderId, "DM_LEAD_SENT", "DM_CONVERSATION", conv.getId(), leadAudit);
        if (dmSseHub != null) {
            Map<String, Object> ssePayload = new java.util.LinkedHashMap<>();
            ssePayload.put("conversationId", conv.getId());
            ssePayload.put("messageId", intro.getId());
            ssePayload.put("senderId", senderId);
            ssePayload.put("cardType", normCardType == null ? "" : normCardType);
            ssePayload.put("cardRefId", cardRefId == null ? 0L : cardRefId);
            dmSseHub.pushToUser(targetId, "dm_lead", ssePayload);
        }
        return toConversationView(conv, senderId);
    }

    @Transactional
    public DmViews.MessageView sendMessage(Long senderId, Long conversationId, String rawBody) {
        return sendMessage(senderId, conversationId, rawBody, null, null);
    }

    @Transactional
    public DmViews.MessageView sendMessage(Long senderId, Long conversationId, String rawBody,
                                           String cardType, Long cardRefId) {
        requireEnabled();
        DmConversation conv = requireParticipant(conversationId, senderId);
        validateBody(rawBody, configService.getInt("dm.message.max_length"), false);
        String normCardType = validateOptionalCard(cardType, cardRefId);
        assertDmAllowed(conv.getUserAId(), conv.getUserBId());
        abac.assertNotBlocked(conv.getUserAId(), conv.getUserBId());

        OffsetDateTime now = OffsetDateTime.now();
        boolean unlockedNow = false;
        if ("PENDING".equals(conv.getState())) {
            if (conv.getIntroSenderId().equals(senderId)) {
                throw new BusinessException(ErrorCode.CONFLICT,
                        "Waiting for the recipient to reply before sending more messages");
            }
            if (conversationMapper.unlockOptimistic(conv.getId(), conv.getVersion(), "REPLY") == 0) {
                throw new BusinessException(ErrorCode.CONFLICT, "Conversation state changed; retry");
            }
            conv.setState("UNLOCKED");
            conv.setUnlockedReason("REPLY");
            conv.setUnlockedAt(now);
            conv.setVersion(conv.getVersion() + 1);
            unlockedNow = true;
        }

        DmMessage msg = insertMessage(conv.getId(), senderId, "TEXT", rawBody, normCardType, cardRefId, now);
        conversationMapper.touchLastMessage(conv.getId(), now);
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("messageId", msg.getId());
        auditLogService.record(senderId, unlockedNow ? "DM_UNLOCKED_BY_REPLY" : "DM_MESSAGE_SENT",
                "DM_CONVERSATION", conv.getId(), details);
        notifyOtherParty(conv, senderId, msg.getId());
        DmViews.MessageView view = new DmViews.MessageView(msg.getId(), conv.getId(), senderId, "TEXT", rawBody,
                msg.getStatus(), msg.getReadAt(), msg.getCreatedAt(), msg.getCardType(), msg.getCardRefId());
        Long recipientId = conv.otherParty(senderId);
        if (dmSseHub != null && recipientId != null) {
            dmSseHub.pushToUser(recipientId, "dm_message", view);
        }
        return view;
    }

    @Transactional
    public void onFollowBack(Long followerId, Long followeeId) {
        if (followerId.equals(followeeId)) {
            return;
        }
        DmConversation conv = conversationMapper.findPair(followerId, followeeId);
        if (conv == null || !"PENDING".equals(conv.getState())
                || !conv.getIntroSenderId().equals(followeeId)) {
            return;
        }
        boolean minorInvolved = !isAdult(followerId) || !isAdult(followeeId);
        if (minorInvolved && !configService.getBoolean("dm.minor.unlock_on_follow_back")) {
            return;
        }
        abac.assertNotBlocked(followerId, followeeId);
        if (conversationMapper.unlockOptimistic(conv.getId(), conv.getVersion(), "FOLLOW_BACK") == 0) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        conversationMapper.touchLastMessage(conv.getId(), now);
        auditLogService.record(followerId, "DM_UNLOCKED_BY_FOLLOW_BACK", "DM_CONVERSATION", conv.getId(),
                Map.of("followerId", followerId, "followeeId", followeeId));
        notifyOtherParty(conv, followerId, conv.getIntroMessageId());
    }

    @Transactional(readOnly = true)
    public CursorPage<DmViews.ConversationView> listConversations(Long userId, String cursor, int limit) {
        requireEnabled();
        int size = Math.max(1, Math.min(50, limit));
        OffsetDateTime beforeTs = null;
        Long beforeId = null;
        if (cursor != null && !cursor.isBlank()) {
            String[] parts = decodeCursor(cursor).split(":");
            if (parts.length == 2) {
                try {
                    beforeTs = OffsetDateTime.ofInstant(
                            java.time.Instant.ofEpochMilli(Long.parseLong(parts[0])), ZoneOffset.UTC);
                    beforeId = Long.parseLong(parts[1]);
                } catch (NumberFormatException ignored) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid cursor");
                }
            }
        }
        List<DmConversation> rows = conversationMapper.listForUser(userId, beforeTs, beforeId, size + 1);
        boolean hasMore = rows.size() > size;
        if (hasMore) rows = rows.subList(0, size);
        List<DmViews.ConversationView> items = new ArrayList<>();
        for (DmConversation c : rows) {
            items.add(toConversationView(c, userId));
        }
        String nextCursor = hasMore && !rows.isEmpty()
                ? encodeCursor(rows.get(rows.size() - 1).getLastMessageAt(), rows.get(rows.size() - 1).getId())
                : null;
        return CursorPage.of(items, nextCursor, hasMore);
    }

    @Transactional
    public CursorPage<DmViews.MessageView> listMessages(Long userId, Long conversationId, String cursor, int limit) {
        requireEnabled();
        DmConversation conv = requireParticipant(conversationId, userId);
        int size = Math.max(1, Math.min(100, limit));
        long beforeId = Long.MAX_VALUE;
        if (cursor != null && !cursor.isBlank()) {
            try {
                beforeId = Long.parseLong(cursor);
            } catch (NumberFormatException e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid cursor");
            }
        }
        List<DmMessage> rows = messageMapper.listBefore(conversationId, beforeId, size + 1);
        boolean hasMore = rows.size() > size;
        if (hasMore) rows = rows.subList(0, size);

        DmConversationHide hide = hideMapper.find(userId, conversationId);
        Long lastReadId = hide == null ? null : hide.getLastReadMessageId();
        List<DmViews.MessageView> items = new ArrayList<>();
        for (DmMessage m : rows) {
            boolean own = m.getSenderId().equals(userId);
            if ("DELETED_BY_SENDER".equals(m.getStatus()) && own) continue;
            if ("DELETED_BY_RECEIVER".equals(m.getStatus()) && !own) continue;
            String body = "RECALLED".equals(m.getStatus()) ? "" : piiProtectionService.decrypt(m.getBodyEncrypted());
            items.add(new DmViews.MessageView(m.getId(), m.getConversationId(), m.getSenderId(), m.getKind(),
                    body, m.getStatus(), m.getReadAt(), m.getCreatedAt(), m.getCardType(), m.getCardRefId()));
        }
        String nextCursor = hasMore && !rows.isEmpty() ? String.valueOf(rows.get(rows.size() - 1).getId()) : null;
        if (lastReadId == null || (beforeId == Long.MAX_VALUE && !rows.isEmpty())) {
            // Reading the newest page advances the read watermark and marks delivered messages read.
            Long maxSeen = rows.isEmpty() ? lastReadId : Math.max(lastReadId == null ? 0L : lastReadId, rows.get(0).getId());
            if (maxSeen != null) {
                hideMapper.upsert(userId, conversationId, maxSeen);
                for (DmMessage m : rows) {
                    if (!m.getSenderId().equals(userId)) messageMapper.markRead(m.getId());
                }
            }
        }
        return CursorPage.of(items, nextCursor, hasMore);
    }

    @Transactional
    public void markRead(Long userId, Long conversationId) {
        requireEnabled();
        DmConversation conv = requireParticipant(conversationId, userId);
        Long maxId = messageMapper.maxMessageId(conversationId);
        if (maxId != null) {
            hideMapper.upsert(userId, conversationId, maxId);
            if (dmSseHub != null) {
                dmSseHub.pushToUser(conv.otherParty(userId), "dm_read",
                        Map.of("conversationId", conversationId, "lastReadMessageId", maxId, "readerId", userId));
            }
        }
    }

    @Transactional
    public void deleteMessage(Long userId, Long conversationId, Long messageId) {
        requireEnabled();
        DmConversation conv = requireParticipant(conversationId, userId);
        DmMessage msg = messageMapper.findById(messageId);
        if (msg == null || !msg.getConversationId().equals(conversationId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Message not found");
        }
        if (msg.getSenderId().equals(userId)) {
            OffsetDateTime since = OffsetDateTime.now().minusSeconds(configService.getInt("dm.recall.window_seconds"));
            if (msg.getCreatedAt().isBefore(since)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Recall window expired");
            }
            if (messageMapper.recall(msg.getId(), userId, since) == 0) {
                throw new BusinessException(ErrorCode.CONFLICT, "Message no longer recallable");
            }
            if (dmSseHub != null) {
                dmSseHub.pushToUser(conv.otherParty(userId), "dm_recalled",
                        Map.of("conversationId", conversationId, "messageId", messageId));
            }
        } else {
            messageMapper.deleteForUser(msg.getId(), conversationId, userId);
        }
        auditLogService.record(userId, "DM_MESSAGE_DELETED", "DM_MESSAGE", messageId, Map.of());
    }

    @Transactional
    public void hideConversation(Long userId, Long conversationId) {
        requireEnabled();
        requireParticipant(conversationId, userId);
        Long maxId = messageMapper.maxMessageId(conversationId);
        hideMapper.upsert(userId, conversationId, maxId);
        auditLogService.record(userId, "DM_CONVERSATION_HIDDEN", "DM_CONVERSATION", conversationId, Map.of());
    }

    @Transactional
    public void reportMessage(Long reporterId, Long messageId, String reason, String description) {
        requireEnabled();
        DmMessage msg = messageMapper.findById(messageId);
        if (msg == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Message not found");
        }
        requireParticipant(msg.getConversationId(), reporterId);
        if (!List.of("HARASSMENT", "NSFW_VIOLATION", "DOXXING", "COMMERCIAL_OR_TICKET_SPAM", "OTHER")
                .contains(reason)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid report reason");
        }
        if (description != null && description.length() > 2000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Report description too long");
        }
        Report r = new Report();
        r.setReporterId(reporterId);
        r.setTargetType("MESSAGE");
        r.setTargetId(messageId);
        r.setReason(reason);
        r.setDescription(description == null ? "" : description);
        r.setStatus("OPEN");
        r.setCreatedAt(OffsetDateTime.now());
        reportMapper.insert(r);
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("reason", reason);
        details.put("reportId", r.getId());
        auditLogService.record(reporterId, "DM_MESSAGE_REPORTED", "DM_MESSAGE", messageId, details);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onFollowBackEvent(DmFollowBackEvent event) {
        onFollowBack(event.followerId(), event.followeeId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNotificationEvent(DmNotificationEvent event) {
        if ("PENDING".equals(event.conversationState())
                && configService.getBoolean("dm.notification.fold_pending_lead")) {
            return;
        }
        notificationService.notifyUser(event.recipientId(), event.actorId(),
                "DM_MESSAGE", "DM_CONVERSATION", event.conversationId(),
                Map.of("messageId", event.messageId() == null ? "" : event.messageId()));
    }

    private String validateOptionalCard(String cardType, Long cardRefId) {
        if (cardType == null || cardType.isBlank()) {
            if (cardRefId != null) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "cardType is required when cardRefId is set");
            }
            return null;
        }
        String normalized = cardType.trim().toUpperCase(java.util.Locale.ROOT);
        if (dmEnhancedService != null) {
            dmEnhancedService.validateInternalCard(normalized, cardRefId);
        } else if (cardRefId == null || cardRefId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "cardRefId is required for internal cards");
        }
        return normalized;
    }

    private DmMessage insertMessage(Long conversationId, Long senderId, String kind, String body,
                                    String cardType, Long cardRefId, OffsetDateTime now) {
        DmMessage m = new DmMessage();
        m.setConversationId(conversationId);
        m.setSenderId(senderId);
        m.setKind(kind);
        m.setBodyEncrypted(piiProtectionService.encrypt(body));
        m.setStatus("NORMAL");
        m.setCardType(cardType);
        m.setCardRefId(cardRefId);
        m.setCreatedAt(now);
        messageMapper.insert(m);
        return m;
    }

    private void notifyOtherParty(DmConversation conv, Long actorId, Long messageId) {
        Long recipientId = conv.otherParty(actorId);
        if (recipientId != null && !recipientId.equals(actorId)) {
            eventPublisher.publishEvent(new DmNotificationEvent(recipientId, actorId, conv.getId(),
                    messageId, conv.getState()));
        }
    }

    private DmConversation requireParticipant(Long conversationId, Long userId) {
        DmConversation conv = conversationMapper.findById(conversationId);
        if (conv == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Conversation not found");
        }
        if (!conv.getUserAId().equals(userId) && !conv.getUserBId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not a participant of this conversation");
        }
        return conv;
    }

    private DmViews.ConversationView toConversationView(DmConversation c, Long viewerId) {
        Long otherId = c.otherParty(viewerId);
        DmConversationHide hide = hideMapper.find(viewerId, c.getId());
        Long lastReadId = hide == null ? null : hide.getLastReadMessageId();
        long unread = messageMapper.countUnread(c.getId(), viewerId, lastReadId);
        String preview = "";
        if ("UNLOCKED".equals(c.getState()) && c.getIntroMessageId() != null) {
            DmMessage intro = messageMapper.findById(c.getIntroMessageId());
            if (intro != null) preview = piiProtectionService.decrypt(intro.getBodyEncrypted());
        }
        return new DmViews.ConversationView(c.getId(), c.getState(), otherId,
                c.getIntroSenderId().equals(viewerId), c.getUnlockedReason(),
                preview, unread, c.getLastMessageAt(), c.getCreatedAt());
    }

    private void requireEnabled() {
        if (!configService.getBoolean("feature.dm.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Feature disabled: feature.dm.enabled");
        }
    }

    private void assertDmAllowed(Long a, Long b) {
        if (userMapper != null) {
            User ua = userMapper.selectById(a);
            User ub = userMapper.selectById(b);
            if ((ua != null && "MEMORIALIZED".equals(ua.getStatus()))
                    || (ub != null && "MEMORIALIZED".equals(ub.getStatus()))) {
                throw new BusinessException(ErrorCode.ACCOUNT_MEMORIALIZED, "Direct messaging is disabled for memorialized accounts");
            }
        }
        boolean adultA = isAdult(a);
        boolean adultB = isAdult(b);
        if (adultA && adultB) {
            return;
        }
        boolean allow = (adultA || adultB)
                ? configService.getBoolean("dm.minor.allow_adult_minor")
                : configService.getBoolean("dm.minor.allow_minor_minor");
        if (!allow) {
            throw new BusinessException(ErrorCode.AGE_RESTRICTED, "DM restricted by minor protection policy");
        }
    }

    private boolean isAdult(Long userId) {
        String tier;
        try {
            tier = minorProtectionService.getEffectiveTier(userId);
        } catch (Exception e) {
            return false;
        }
        var profile = minorProtectionService.getProfile(userId);
        boolean teenMode = profile != null && Boolean.TRUE.equals(profile.getTeenModeEnabled());
        return "ADULT".equals(tier) && !teenMode;
    }

    private void validateBody(String rawBody, int maxLength, boolean isIntro) {
        if (rawBody == null || rawBody.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Message body must not be blank");
        }
        String sanitized = safety.sanitizePlainText(rawBody);
        if (!sanitized.equals(rawBody)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Only plain text is allowed");
        }
        if (rawBody.length() > maxLength) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Message body too long");
        }
        if (rawBody.contains("@")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Mentions are not allowed in DMs");
        }
        if (RICH_MARKER_PATTERN.matcher(rawBody).find()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Rich media and markup are not allowed");
        }
        if (isIntro && configService.getBoolean("dm.intro.forbid_urls") && URL_PATTERN.matcher(rawBody).find()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Links are not allowed in an icebreaker");
        }
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(rawBody);
        if (check != null && check.decision() != ContentSafetyGateway.Decision.PASS) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, "Message rejected by safety policy");
        }
    }

    private static String encodeCursor(OffsetDateTime ts, Long id) {
        String raw = ts.toInstant().toEpochMilli() + ":" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeCursor(String cursor) {
        try {
            return new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid cursor");
        }
    }

    public record DmNotificationEvent(Long recipientId, Long actorId, Long conversationId,
                                      Long messageId, String conversationState) {
    }

    public record DmFollowBackEvent(Long followerId, Long followeeId) {
    }
}
