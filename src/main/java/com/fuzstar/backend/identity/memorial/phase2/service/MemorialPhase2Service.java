package com.fuzstar.backend.identity.memorial.phase2.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.memorial.phase2.mapper.MemorialFeaturedItemMapper;
import com.fuzstar.backend.identity.memorial.phase2.mapper.MemorialTributeMapper;
import com.fuzstar.backend.identity.memorial.phase2.mapper.UserLegacyContactMapper;
import com.fuzstar.backend.identity.memorial.phase2.model.MemorialFeaturedItem;
import com.fuzstar.backend.identity.memorial.phase2.model.MemorialTribute;
import com.fuzstar.backend.identity.memorial.phase2.model.UserLegacyContact;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class MemorialPhase2Service {

    private static final Set<String> VALID_TRIBUTE_TYPES = Set.of("FLOWER", "MESSAGE");
    private static final Set<String> VALID_ITEM_TYPES = Set.of("ARTWORK", "FURSONA");

    private final UserLegacyContactMapper legacyContactMapper;
    private final MemorialTributeMapper tributeMapper;
    private final MemorialFeaturedItemMapper featuredItemMapper;
    private final UserMapper userMapper;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    public MemorialPhase2Service(UserLegacyContactMapper legacyContactMapper,
                                 MemorialTributeMapper tributeMapper,
                                 MemorialFeaturedItemMapper featuredItemMapper,
                                 UserMapper userMapper,
                                 DynamicConfigService configService,
                                 AuditLogService auditLogService) {
        this.legacyContactMapper = legacyContactMapper;
        this.tributeMapper = tributeMapper;
        this.featuredItemMapper = featuredItemMapper;
        this.userMapper = userMapper;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public UserLegacyContact designateLegacyContact(Long userId, Long contactUserId, String note) {
        if (!configService.getBoolean("memorial.legacy_contact.enabled", true)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Legacy contact feature is disabled");
        }
        if (userId.equals(contactUserId)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Cannot designate yourself as legacy contact");
        }
        if (userMapper.selectById(contactUserId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Target contact user not found");
        }
        UserLegacyContact existing = legacyContactMapper.selectOne(new LambdaQueryWrapper<UserLegacyContact>()
                .eq(UserLegacyContact::getUserId, userId)
                .eq(UserLegacyContact::getContactUserId, contactUserId));
        OffsetDateTime now = OffsetDateTime.now();
        if (existing != null) {
            existing.setStatus("PENDING");
            existing.setNote(note == null ? "" : note.trim());
            existing.setUpdatedAt(now);
            legacyContactMapper.updateById(existing);
            return existing;
        }
        UserLegacyContact lc = new UserLegacyContact();
        lc.setUserId(userId);
        lc.setContactUserId(contactUserId);
        lc.setStatus("PENDING");
        lc.setNote(note == null ? "" : note.trim());
        lc.setCreatedAt(now);
        lc.setUpdatedAt(now);
        legacyContactMapper.insert(lc);
        return lc;
    }

    @Transactional
    public UserLegacyContact respondLegacyContact(Long contactUserId, Long recordId, boolean accept) {
        UserLegacyContact lc = legacyContactMapper.selectById(recordId);
        if (lc == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Legacy contact request not found");
        }
        if (!lc.getContactUserId().equals(contactUserId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only designated contact can respond");
        }
        lc.setStatus(accept ? "ACTIVE" : "REVOKED");
        lc.setUpdatedAt(OffsetDateTime.now());
        legacyContactMapper.updateById(lc);
        return lc;
    }

    public List<UserLegacyContact> listMyLegacyContacts(Long userId) {
        return legacyContactMapper.selectList(new LambdaQueryWrapper<UserLegacyContact>()
                .eq(UserLegacyContact::getUserId, userId)
                .orderByDesc(UserLegacyContact::getUpdatedAt));
    }

    @Transactional
    public MemorialTribute submitTribute(Long authorId, Long memorialUserId, String rawType, String content) {
        if (!configService.getBoolean("memorial.tributes.enabled", true)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Memorial tributes feature is disabled");
        }
        String type = rawType == null ? "FLOWER" : rawType.trim().toUpperCase();
        if (!VALID_TRIBUTE_TYPES.contains(type)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid tributeType: " + type);
        }
        int dailyLimit = Math.max(1, configService.getInt("memorial.tributes.daily_limit_per_user", 5));
        OffsetDateTime since = OffsetDateTime.now().minusDays(1);
        Long recent = tributeMapper.selectCount(new LambdaQueryWrapper<MemorialTribute>()
                .eq(MemorialTribute::getAuthorId, authorId)
                .ge(MemorialTribute::getCreatedAt, since));
        if (recent != null && recent >= dailyLimit) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Daily tribute limit reached: " + dailyLimit);
        }
        boolean requireMod = configService.getBoolean("memorial.tributes.require_moderation", true);
        MemorialTribute t = new MemorialTribute();
        t.setMemorialUserId(memorialUserId);
        t.setAuthorId(authorId);
        t.setTributeType(type);
        t.setContent(content == null ? "" : content.trim());
        t.setStatus(requireMod ? "PENDING" : "VISIBLE");
        t.setCreatedAt(OffsetDateTime.now());
        tributeMapper.insert(t);
        return t;
    }

    public List<MemorialTribute> listVisibleTributes(Long memorialUserId) {
        return tributeMapper.selectList(new LambdaQueryWrapper<MemorialTribute>()
                .eq(MemorialTribute::getMemorialUserId, memorialUserId)
                .eq(MemorialTribute::getStatus, "VISIBLE")
                .orderByDesc(MemorialTribute::getCreatedAt)
                .last("LIMIT 100"));
    }

    @Transactional
    public MemorialTribute reviewTribute(Long actorId, Long tributeId, boolean approve) {
        MemorialTribute t = tributeMapper.selectById(tributeId);
        if (t == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Tribute not found");
        }
        t.setStatus(approve ? "VISIBLE" : "REJECTED");
        tributeMapper.updateById(t);
        if (auditLogService != null) {
            auditLogService.record(actorId, approve ? "MEMORIAL_TRIBUTE_APPROVED" : "MEMORIAL_TRIBUTE_REJECTED",
                    "MEMORIAL_TRIBUTE", tributeId, Map.of("memorialUserId", String.valueOf(t.getMemorialUserId())));
        }
        return t;
    }

    public List<MemorialFeaturedItem> listFeaturedItems(Long memorialUserId) {
        return featuredItemMapper.selectList(new LambdaQueryWrapper<MemorialFeaturedItem>()
                .eq(MemorialFeaturedItem::getMemorialUserId, memorialUserId)
                .orderByAsc(MemorialFeaturedItem::getSortOrder));
    }

    @Transactional
    public MemorialFeaturedItem addFeaturedItem(Long actorId, Long memorialUserId, String rawItemType, Long itemId, int sortOrder) {
        String itemType = rawItemType == null ? "" : rawItemType.trim().toUpperCase();
        if (!VALID_ITEM_TYPES.contains(itemType)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid itemType: " + itemType);
        }
        MemorialFeaturedItem item = new MemorialFeaturedItem();
        item.setMemorialUserId(memorialUserId);
        item.setItemType(itemType);
        item.setItemId(itemId);
        item.setSortOrder(sortOrder);
        item.setCreatedAt(OffsetDateTime.now());
        featuredItemMapper.insert(item);
        if (auditLogService != null) {
            auditLogService.record(actorId, "MEMORIAL_FEATURED_ADDED", "USER", memorialUserId,
                    Map.of("itemType", itemType, "itemId", String.valueOf(itemId)));
        }
        return item;
    }
}
