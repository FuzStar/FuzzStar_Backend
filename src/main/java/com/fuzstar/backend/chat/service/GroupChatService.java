package com.fuzstar.backend.chat.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.chat.mapper.ChatMessageMapper;
import com.fuzstar.backend.chat.mapper.ChatRoomMapper;
import com.fuzstar.backend.chat.mapper.ChatRoomMemberMapper;
import com.fuzstar.backend.chat.model.ChatMessage;
import com.fuzstar.backend.chat.model.ChatRoom;
import com.fuzstar.backend.chat.model.ChatRoomMember;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.compliance.age.model.UserAgeProfile;
import com.fuzstar.backend.compliance.age.service.MinorProtectionService;
import com.fuzstar.backend.compliance.kyc.service.KycVerificationService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.risk.service.RiskEngineService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class GroupChatService {

    private static final String SLOW_MODE_PREFIX = "chat:slow:";
    private static final String WS_TICKET_PREFIX = "chat:ws_ticket:";
    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?i)(https?://|www\\.|\\b[a-z0-9-]+\\.(com|cn|net|org|io|co|app|link|xyz|top|me|tv|cc|gg|dev|edu|gov)\\b)");
    private static final Set<String> VALID_ROOM_TYPES = Set.of("PUBLIC_TOPIC", "CLUB", "CONVENTION_TEMP", "PRIVATE_INVITE");
    private static final Set<String> VALID_AGE_POLICIES = Set.of("ADULT_ONLY", "MINOR_ONLY", "ALL_AGES", "STRICT_SEPARATED");

    private final ChatRoomMapper roomMapper;
    private final ChatRoomMemberMapper memberMapper;
    private final ChatMessageMapper messageMapper;
    private final ChatRealtimeHub realtimeHub;
    private final DynamicConfigService configService;
    private final StringRedisTemplate redisTemplate;
    @Autowired(required = false)
    private RiskEngineService riskEngineService;
    private final MinorProtectionService minorProtectionService;
    @Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;
    @Autowired(required = false)
    private KycVerificationService kycVerificationService;

    public GroupChatService(ChatRoomMapper roomMapper,
                            ChatRoomMemberMapper memberMapper,
                            ChatMessageMapper messageMapper,
                            ChatRealtimeHub realtimeHub,
                            DynamicConfigService configService,
                            StringRedisTemplate redisTemplate,
                            MinorProtectionService minorProtectionService) {
        this.roomMapper = roomMapper;
        this.memberMapper = memberMapper;
        this.messageMapper = messageMapper;
        this.realtimeHub = realtimeHub;
        this.configService = configService;
        this.redisTemplate = redisTemplate;
        this.minorProtectionService = minorProtectionService;
    }

    private void requireEnabled() {
        if (!configService.getBoolean("feature.group_chat.enabled", true)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Group chat feature is disabled");
        }
    }

    @Transactional
    public ChatRoom createRoom(Long ownerId, String roomKey, String roomType, String title,
                               String description, String minAgePolicy, Integer slowModeSeconds, Integer maxMembers) {
        requireEnabled();
        if (kycVerificationService != null) {
            kycVerificationService.requireKycForScene(ownerId, "CREATE_GROUP_CHAT");
            if (configService.getBoolean("chat.room.require_kyc_for_create", false)
                    && Boolean.TRUE.equals(kycVerificationService.capabilities().get("configured"))
                    && !kycVerificationService.isUserVerified(ownerId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Strong eKYC verification is required to create a group chat room");
            }
        }
        String key = roomKey.trim().toLowerCase(Locale.ROOT);
        if (roomMapper.selectOne(new LambdaQueryWrapper<ChatRoom>().eq(ChatRoom::getRoomKey, key)) != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "Room key already exists: " + key);
        }
        String type = roomType == null ? "PUBLIC_TOPIC" : roomType.trim().toUpperCase(Locale.ROOT);
        if (!VALID_ROOM_TYPES.contains(type)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid roomType: " + type);
        }
        String agePolicy = minAgePolicy == null ? "STRICT_SEPARATED" : minAgePolicy.trim().toUpperCase(Locale.ROOT);
        if (!VALID_AGE_POLICIES.contains(agePolicy)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid minAgePolicy: " + agePolicy);
        }
        if ("ADULT_ONLY".equals(agePolicy) && !isConfirmedAdult(ownerId)) {
            throw new BusinessException(ErrorCode.AGE_RESTRICTED, "Only verified adults can create ADULT_ONLY rooms");
        }
        if ("MINOR_ONLY".equals(agePolicy) && !isMinorOrTeen(ownerId)) {
            throw new BusinessException(ErrorCode.AGE_RESTRICTED, "Adults cannot create MINOR_ONLY rooms");
        }

        int defaultMax = Math.max(2, configService.getInt("chat.room.default_max_members", 200));
        int defaultSlow = Math.max(0, configService.getInt("chat.room.default_slow_mode_seconds", 3));
        OffsetDateTime now = OffsetDateTime.now();

        ChatRoom room = new ChatRoom();
        room.setRoomKey(key);
        room.setRoomType(type);
        room.setTitle(title.trim());
        room.setDescription(description == null ? "" : description.trim());
        room.setOwnerId(ownerId);
        room.setMinAgePolicy(agePolicy);
        room.setSlowModeSeconds(slowModeSeconds == null ? defaultSlow : Math.max(0, slowModeSeconds));
        room.setMaxMembers(maxMembers == null ? defaultMax : Math.max(2, maxMembers));
        room.setAllowImages(true);
        room.setAllowLinks(true);
        room.setStatus("ACTIVE");
        room.setCreatedAt(now);
        room.setUpdatedAt(now);
        roomMapper.insert(room);

        ChatRoomMember ownerMember = new ChatRoomMember();
        ownerMember.setRoomId(room.getId());
        ownerMember.setUserId(ownerId);
        ownerMember.setRole("OWNER");
        ownerMember.setJoinedAt(now);
        memberMapper.insert(ownerMember);
        return room;
    }

    public List<ChatRoom> listActiveRooms() {
        return listActiveRooms(50);
    }

    public List<ChatRoom> listActiveRooms(int limit) {
        requireEnabled();
        int safeLimit = Math.max(1, Math.min(100, limit));
        return roomMapper.selectList(new LambdaQueryWrapper<ChatRoom>()
                .eq(ChatRoom::getStatus, "ACTIVE")
                .ne(ChatRoom::getRoomType, "PRIVATE_INVITE")
                .orderByDesc(ChatRoom::getCreatedAt)
                .last("LIMIT " + safeLimit));
    }

    @Transactional
    public ChatRoomMember joinRoom(Long userId, Long roomId) {
        requireEnabled();
        ChatRoom room = requireRoom(roomId);
        if (!"ACTIVE".equals(room.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Room is not active");
        }
        ChatRoomMember existing = findMember(roomId, userId);
        if (existing != null) {
            return existing;
        }
        if ("PRIVATE_INVITE".equalsIgnoreCase(room.getRoomType())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "This room is invite-only");
        }
        assertAgePolicyAllowsJoin(room, userId);
        return insertMemberChecked(room, userId);
    }

    @Transactional
    public ChatRoomMember inviteMember(Long actorId, Long roomId, Long targetUserId, boolean isAdmin) {
        requireEnabled();
        ChatRoom room = requireRoom(roomId);
        if (!"ACTIVE".equals(room.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Room is not active");
        }
        ChatRoomMember actor = findMember(roomId, actorId);
        boolean canInvite = isAdmin || (actor != null && Set.of("OWNER", "ADMIN", "MOD").contains(actor.getRole()));
        if (!canInvite) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Insufficient room role to invite members");
        }
        ChatRoomMember existing = findMember(roomId, targetUserId);
        if (existing != null) {
            return existing;
        }
        assertAgePolicyAllowsJoin(room, targetUserId);
        return insertMemberChecked(room, targetUserId);
    }

    private ChatRoomMember insertMemberChecked(ChatRoom room, Long userId) {
        Long count = memberMapper.selectCount(new LambdaQueryWrapper<ChatRoomMember>()
                .eq(ChatRoomMember::getRoomId, room.getId()));
        if (count != null && count >= room.getMaxMembers()) {
            throw new BusinessException(ErrorCode.CONFLICT, "Room is full");
        }
        ChatRoomMember m = new ChatRoomMember();
        m.setRoomId(room.getId());
        m.setUserId(userId);
        m.setRole("MEMBER");
        m.setJoinedAt(OffsetDateTime.now());
        memberMapper.insert(m);
        return m;
    }

    @Transactional
    public void leaveRoom(Long userId, Long roomId) {
        memberMapper.delete(new LambdaQueryWrapper<ChatRoomMember>()
                .eq(ChatRoomMember::getRoomId, roomId)
                .eq(ChatRoomMember::getUserId, userId));
    }

    @Transactional
    public ChatMessage sendMessage(Long senderId, Long roomId, String content, Long replyToMsgId, String msgType) {
        return sendMessage(senderId, roomId, content, replyToMsgId, msgType, null);
    }

    @Transactional
    public ChatMessage sendMessage(Long senderId, Long roomId, String content, Long replyToMsgId,
                                   String msgType, String rawClientMsgId) {
        requireEnabled();
        String clientMsgId = (rawClientMsgId == null || rawClientMsgId.isBlank()) ? null : rawClientMsgId.trim();
        if (clientMsgId != null) {
            ChatMessage existing = messageMapper.selectOne(new LambdaQueryWrapper<ChatMessage>()
                    .eq(ChatMessage::getRoomId, roomId)
                    .eq(ChatMessage::getSenderId, senderId)
                    .eq(ChatMessage::getClientMsgId, clientMsgId));
            if (existing != null) {
                return existing;
            }
        }
        ChatRoom room = requireRoom(roomId);
        if (!"ACTIVE".equals(room.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Room is read-only or archived");
        }
        ChatRoomMember member = findMember(roomId, senderId);
        if (member == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Join the room before sending messages");
        }
        if (member.getMutedUntil() != null && member.getMutedUntil().isAfter(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "You are muted in this room");
        }
        int maxLen = Math.max(1, configService.getInt("chat.message.max_length", 1000));
        if (content == null || content.isBlank() || content.length() > maxLen) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Message length must be 1.." + maxLen);
        }
        String normType = (msgType == null || msgType.isBlank()) ? "TEXT" : msgType.trim().toUpperCase(Locale.ROOT);
        if ("IMAGE".equals(normType) && !Boolean.TRUE.equals(room.getAllowImages())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Images are disabled in this room");
        }
        if (!Boolean.TRUE.equals(room.getAllowLinks()) && URL_PATTERN.matcher(content).find()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "External links are disabled in this room");
        }
        if (safety != null) {
            ContentSafetyGateway.SafetyCheckResult check = safety.checkText(content);
            if (check != null && check.decision() != ContentSafetyGateway.Decision.PASS) {
                throw new BusinessException(ErrorCode.CONTENT_BLOCKED, "Message rejected by content safety policy");
            }
        }
        int slowSec = room.getSlowModeSeconds() == null ? 0 : room.getSlowModeSeconds();
        if (slowSec > 0 && "MEMBER".equals(member.getRole())) {
            String slowKey = SLOW_MODE_PREFIX + roomId + ":" + senderId;
            Boolean allowed = redisTemplate.opsForValue().setIfAbsent(slowKey, "1", Duration.ofSeconds(slowSec));
            if (Boolean.FALSE.equals(allowed)) {
                throw new BusinessException(ErrorCode.RATE_LIMITED, "Slow mode active, please wait " + slowSec + "s");
            }
        }
        int riskScore = 0;
        if (riskEngineService != null) {
            RiskEngineService.RiskDecision decision = riskEngineService.enforceOrThrow(
                    new RiskEngineService.RiskContext(senderId, false, "CHAT_MSG", "", "", "CHAT_ROOM", String.valueOf(roomId)));
            riskScore = decision.score();
        }
        ChatMessage msg = new ChatMessage();
        msg.setRoomId(roomId);
        msg.setSenderId(senderId);
        msg.setReplyToMsgId(replyToMsgId);
        msg.setMsgType(normType);
        msg.setContent(content.trim());
        msg.setAttachmentsJson("[]");
        msg.setClientMsgId(clientMsgId);
        msg.setRiskScore(riskScore);
        msg.setStatus("VISIBLE");
        msg.setCreatedAt(OffsetDateTime.now());
        messageMapper.insert(msg);

        realtimeHub.broadcast(roomId, "message", msg);
        return msg;
    }

    public List<ChatMessage> listMessages(Long userId, Long roomId, int limit) {
        requireEnabled();
        if (findMember(roomId, userId) == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Join the room to read messages");
        }
        int safeLimit = Math.max(1, Math.min(100, limit));
        return messageMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getRoomId, roomId)
                .eq(ChatMessage::getStatus, "VISIBLE")
                .orderByDesc(ChatMessage::getId)
                .last("LIMIT " + safeLimit));
    }

    /**
     * Incremental reconnect delta sync: returns visible messages strictly newer than afterId in ascending order.
     */
    public List<ChatMessage> listMessagesAfter(Long userId, Long roomId, long afterId, int limit) {
        requireEnabled();
        if (findMember(roomId, userId) == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Join the room to sync messages");
        }
        int safeLimit = Math.max(1, Math.min(100, limit));
        return messageMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getRoomId, roomId)
                .eq(ChatMessage::getStatus, "VISIBLE")
                .gt(ChatMessage::getId, Math.max(0L, afterId))
                .orderByAsc(ChatMessage::getId)
                .last("LIMIT " + safeLimit));
    }

    @Transactional
    public ChatMessage recallMessage(Long userId, Long roomId, Long messageId, boolean isAdmin) {
        requireEnabled();
        ChatMessage msg = messageMapper.selectById(messageId);
        if (msg == null || !msg.getRoomId().equals(roomId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Message not found");
        }
        if (!isAdmin && !msg.getSenderId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Cannot recall another user's message");
        }
        int windowSec = Math.max(10, configService.getInt("chat.message.recall_window_seconds", 180));
        if (!isAdmin && msg.getCreatedAt().plusSeconds(windowSec).isBefore(OffsetDateTime.now())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Recall window expired");
        }
        msg.setStatus("DELETED");
        msg.setRecalledAt(OffsetDateTime.now());
        messageMapper.updateById(msg);
        realtimeHub.broadcast(roomId, "recall", Map.of("messageId", messageId));
        return msg;
    }

    @Transactional
    public ChatRoomMember muteMember(Long actorId, Long roomId, Long targetUserId, int minutes, boolean isAdmin) {
        requireEnabled();
        ChatRoomMember actor = findMember(roomId, actorId);
        boolean canMute = isAdmin || (actor != null && Set.of("OWNER", "ADMIN", "MOD").contains(actor.getRole()));
        if (!canMute) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Insufficient room role to mute members");
        }
        ChatRoomMember target = findMember(roomId, targetUserId);
        if (target == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Member not found");
        }
        target.setMutedUntil(minutes <= 0 ? null : OffsetDateTime.now().plusMinutes(minutes));
        memberMapper.updateById(target);
        return target;
    }

    /**
     * Issues a single-use 30-second WebSocket handshake ticket so long-lived JWTs never appear in query URLs/access logs.
     */
    public Map<String, Object> issueWsTicket(Long userId, Long roomId) {
        requireEnabled();
        if (findMember(roomId, userId) == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Join the room before requesting a WebSocket ticket");
        }
        String ticket = "wst_" + UUID.randomUUID().toString().replace("-", "");
        redisTemplate.opsForValue().set(WS_TICKET_PREFIX + ticket, userId + ":" + roomId, Duration.ofSeconds(30));
        return Map.of("ticket", ticket, "roomId", roomId, "expiresInSeconds", 30);
    }

    public Long consumeWsTicket(String ticket, Long expectedRoomId) {
        if (ticket == null || ticket.isBlank() || expectedRoomId == null) {
            return null;
        }
        String val = redisTemplate.opsForValue().getAndDelete(WS_TICKET_PREFIX + ticket.trim());
        if (val == null) {
            return null;
        }
        String[] parts = val.split(":", 2);
        if (parts.length != 2) {
            return null;
        }
        try {
            long uid = Long.parseLong(parts[0]);
            long rid = Long.parseLong(parts[1]);
            return rid == expectedRoomId ? uid : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public Map<String, Object> capabilities() {
        return Map.of(
                "enabled", configService.getBoolean("feature.group_chat.enabled", true),
                "transportMode", realtimeHub.transportMode(),
                "sseEndpoint", "/api/v1/chat/rooms/{roomId}/stream",
                "wsEndpoint", "/ws/chat/rooms/{roomId}?ticket={wsTicket}",
                "wsTicketEndpoint", "/api/v1/chat/rooms/{roomId}/ws-ticket",
                "minorIsolationMode", configService.getString("chat.minor_isolation_mode", "STRICT_BLOCK")
        );
    }

    private void assertAgePolicyAllowsJoin(ChatRoom room, Long userId) {
        if (minorProtectionService == null) {
            return;
        }
        String policy = room.getMinAgePolicy() == null ? "STRICT_SEPARATED" : room.getMinAgePolicy().toUpperCase(Locale.ROOT);
        String isolationMode = configService.getString("chat.minor_isolation_mode", "STRICT_BLOCK").trim().toUpperCase(Locale.ROOT);
        boolean userMinor = isMinorOrTeen(userId);
        boolean userAdult = isConfirmedAdult(userId);

        if ("ADULT_ONLY".equals(policy)) {
            if (!userAdult) {
                throw new BusinessException(ErrorCode.AGE_RESTRICTED, "This room is restricted to verified adults");
            }
            return;
        }
        if ("MINOR_ONLY".equals(policy)) {
            if (!userMinor) {
                throw new BusinessException(ErrorCode.AGE_RESTRICTED, "Adults cannot join minor-only rooms");
            }
            return;
        }
        boolean ownerMinor = isMinorOrTeen(room.getOwnerId());
        boolean ownerAdult = isConfirmedAdult(room.getOwnerId());
        if ("STRICT_SEPARATED".equals(policy) || "STRICT_BLOCK".equals(isolationMode)) {
            if ((userMinor && !ownerMinor) || (ownerMinor && !userMinor)
                    || (userMinor && ownerAdult) || (userAdult && ownerMinor)) {
                throw new BusinessException(ErrorCode.AGE_RESTRICTED, "Minor protection policy forbids mixed adult-minor group chats");
            }
        }
    }

    private boolean isMinorOrTeen(Long userId) {
        if (minorProtectionService == null || userId == null) {
            return false;
        }
        try {
            String tier = minorProtectionService.getEffectiveTier(userId);
            if ("MINOR".equals(tier) || "MINOR_VERIFIED".equals(tier)) {
                return true;
            }
            UserAgeProfile p = minorProtectionService.getProfile(userId);
            return p != null && Boolean.TRUE.equals(p.getTeenModeEnabled());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isConfirmedAdult(Long userId) {
        if (minorProtectionService == null || userId == null) {
            return false;
        }
        try {
            if (isMinorOrTeen(userId)) {
                return false;
            }
            return "ADULT".equals(minorProtectionService.getEffectiveTier(userId));
        } catch (Exception e) {
            return false;
        }
    }

    private ChatRoom requireRoom(Long roomId) {
        ChatRoom r = roomMapper.selectById(roomId);
        if (r == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Chat room not found");
        }
        return r;
    }

    private ChatRoomMember findMember(Long roomId, Long userId) {
        return memberMapper.selectOne(new LambdaQueryWrapper<ChatRoomMember>()
                .eq(ChatRoomMember::getRoomId, roomId)
                .eq(ChatRoomMember::getUserId, userId));
    }
}
