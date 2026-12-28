package com.fuzstar.backend.engagement.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import com.fuzstar.backend.engagement.mapper.*;
import com.fuzstar.backend.engagement.model.*;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class CommunityCurationService {

    private static final Set<String> GUESTBOOK_TARGET_TYPES = Set.of("USER", "FURSONA");
    private static final Set<String> PRIVILEGED_ROLES = Set.of("ADMIN", "MODERATOR");

    private final GuestbookEntryMapper guestbookMapper;
    private final CuratedCollectionMapper collectionMapper;
    private final CuratedCollectionItemMapper collectionItemMapper;
    private final SocialCardMapper socialCardMapper;
    private final ArtworkContentWarningMapper cwMapper;
    private final UserCwPreferenceMapper cwPrefMapper;
    private final DynamicConfigService configService;

    @Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;
    @Autowired(required = false)
    private ArtworkMapper artworkMapper;
    @Autowired(required = false)
    private FursonaMapper fursonaMapper;
    @Autowired(required = false)
    private UserMapper userMapper;
    @Autowired(required = false)
    private AbacPolicyEngine abac;
    @Autowired(required = false)
    private UserFollowMapper userFollowMapper;

    public CommunityCurationService(GuestbookEntryMapper guestbookMapper,
                                    CuratedCollectionMapper collectionMapper,
                                    CuratedCollectionItemMapper collectionItemMapper,
                                    SocialCardMapper socialCardMapper,
                                    ArtworkContentWarningMapper cwMapper,
                                    UserCwPreferenceMapper cwPrefMapper,
                                    DynamicConfigService configService) {
        this.guestbookMapper = guestbookMapper;
        this.collectionMapper = collectionMapper;
        this.collectionItemMapper = collectionItemMapper;
        this.socialCardMapper = socialCardMapper;
        this.cwMapper = cwMapper;
        this.cwPrefMapper = cwPrefMapper;
        this.configService = configService;
    }

    // 5. Public Guestbook / Shoutbox
    @Transactional
    public GuestbookEntry postGuestbook(String targetType, Long targetId, Long authorId, String content) {
        if (!configService.getBoolean("feature.guestbook.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Guestbook is disabled");
        }
        String type = normalizeTargetType(targetType);
        if (targetId == null || targetId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetId is required");
        }
        assertGuestbookTargetVisible(type, targetId, authorId, "USER");
        if (abac != null && "USER".equals(type)) {
            abac.assertNotBlocked(authorId, targetId);
        }
        GuestbookEntry entry = new GuestbookEntry();
        entry.setTargetType(type);
        entry.setTargetId(targetId);
        entry.setAuthorId(authorId);
        entry.setContent(cleanText(content, 500, "content", false));
        entry.setPinned(false);
        entry.setCreatedAt(OffsetDateTime.now());
        guestbookMapper.insert(entry);
        return entry;
    }

    public List<GuestbookEntry> listGuestbook(String targetType, Long targetId) {
        return listGuestbook(targetType, targetId, null, null);
    }

    public List<GuestbookEntry> listGuestbook(String targetType, Long targetId, Long viewerId, String viewerRole) {
        String type = normalizeTargetType(targetType);
        if (targetId == null || targetId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetId is required");
        }
        assertGuestbookTargetVisible(type, targetId, viewerId, viewerRole);
        return guestbookMapper.selectList(new LambdaQueryWrapper<GuestbookEntry>()
                .eq(GuestbookEntry::getTargetType, type)
                .eq(GuestbookEntry::getTargetId, targetId)
                .isNull(GuestbookEntry::getDeletedAt)
                .orderByDesc(GuestbookEntry::getPinned)
                .orderByDesc(GuestbookEntry::getCreatedAt)
                .last("LIMIT 200"));
    }

    @Transactional
    public void deleteGuestbook(Long entryId, Long operatorId) {
        deleteGuestbook(entryId, operatorId, null);
    }

    @Transactional
    public void deleteGuestbook(Long entryId, Long operatorId, String operatorRole) {
        GuestbookEntry entry = guestbookMapper.selectById(entryId);
        if (entry == null || entry.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Guestbook entry not found");
        }
        boolean privileged = operatorRole != null && PRIVILEGED_ROLES.contains(operatorRole.toUpperCase(Locale.ROOT));
        boolean author = operatorId != null && Objects.equals(entry.getAuthorId(), operatorId);
        boolean targetOwner = isGuestbookTargetOwner(entry, operatorId);
        if (!privileged && !author && !targetOwner) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the author, page owner or a moderator can delete this entry");
        }
        entry.setDeletedAt(OffsetDateTime.now());
        guestbookMapper.updateById(entry);
    }

    // 6. Cross-Author Curated Collections
    @Transactional
    public CuratedCollection createCollection(Long ownerId, String title, String description, String visibility) {
        if (!configService.getBoolean("feature.curated_collections.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Curated collections are disabled");
        }
        String vis = visibility == null ? "PUBLIC" : visibility.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("PUBLIC", "PRIVATE").contains(vis)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "visibility must be PUBLIC or PRIVATE");
        }
        OffsetDateTime now = OffsetDateTime.now();
        CuratedCollection col = new CuratedCollection();
        col.setOwnerId(ownerId);
        col.setTitle(cleanText(title, 120, "title", false));
        col.setDescription(cleanText(description, 2000, "description", true));
        col.setVisibility(vis);
        col.setCreatedAt(now);
        col.setUpdatedAt(now);
        collectionMapper.insert(col);
        return col;
    }

    @Transactional
    public CuratedCollectionItem addItemToCollection(Long collectionId, Long ownerId, Long artworkId, String note, int sortOrder) {
        CuratedCollection col = collectionMapper.selectById(collectionId);
        if (col == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Collection not found");
        }
        if (!Objects.equals(col.getOwnerId(), ownerId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the collection owner can curate items");
        }
        if (artworkId == null || artworkId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "artworkId is required");
        }
        if (artworkMapper != null) {
            Artwork artwork = artworkMapper.selectById(artworkId);
            if (artwork == null || artwork.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
            }
            if (abac != null) {
                abac.assertCanViewArtwork(ownerId, "USER", artwork.getAuthorUserId(),
                        artwork.getVisibility(), artwork.getModerationStatus(), artwork.getPublishStatus());
            }
        }
        Long existing = collectionItemMapper.selectCount(new LambdaQueryWrapper<CuratedCollectionItem>()
                .eq(CuratedCollectionItem::getCollectionId, collectionId)
                .eq(CuratedCollectionItem::getArtworkId, artworkId));
        if (existing != null && existing > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "Artwork is already in this collection");
        }
        CuratedCollectionItem item = new CuratedCollectionItem();
        item.setCollectionId(collectionId);
        item.setArtworkId(artworkId);
        item.setCuratorNote(cleanText(note, 300, "curatorNote", true));
        item.setSortOrder(sortOrder);
        item.setAddedAt(OffsetDateTime.now());
        collectionItemMapper.insert(item);
        return item;
    }

    public List<CuratedCollection> listPublicCollections() {
        return collectionMapper.selectList(new LambdaQueryWrapper<CuratedCollection>()
                .eq(CuratedCollection::getVisibility, "PUBLIC")
                .orderByDesc(CuratedCollection::getCreatedAt)
                .last("LIMIT 100"));
    }

    public List<CuratedCollectionItem> listCollectionItems(Long collectionId) {
        return listCollectionItems(collectionId, null, null);
    }

    public List<CuratedCollectionItem> listCollectionItems(Long collectionId, Long viewerId, String viewerRole) {
        CuratedCollection col = collectionMapper.selectById(collectionId);
        if (col == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Collection not found");
        }
        boolean privileged = viewerRole != null && PRIVILEGED_ROLES.contains(viewerRole.toUpperCase(Locale.ROOT));
        if ("PRIVATE".equalsIgnoreCase(col.getVisibility())
                && !privileged && (viewerId == null || !Objects.equals(viewerId, col.getOwnerId()))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "This collection is private");
        }
        return collectionItemMapper.selectList(new LambdaQueryWrapper<CuratedCollectionItem>()
                .eq(CuratedCollectionItem::getCollectionId, collectionId)
                .orderByAsc(CuratedCollectionItem::getSortOrder)
                .last("LIMIT 500"));
    }

    // 7. Expiring Social Card Exchange
    @Transactional
    public SocialCard publishSocialCard(Long userId, String headline, String region,
                                        List<String> speciesTags, List<String> interestTags,
                                        List<String> frequentConventions, String externalContactHint,
                                        boolean mutualOnlyContact, int ttlDays) {
        if (!configService.getBoolean("feature.social_cards.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Social cards are disabled");
        }
        int maxDays = Math.max(1, configService.getInt("engagement.social_card.max_ttl_days"));
        int effectiveDays = Math.max(1, Math.min(maxDays, ttlDays));
        OffsetDateTime now = OffsetDateTime.now();

        SocialCard card = new SocialCard();
        card.setUserId(userId);
        card.setHeadline(cleanText(headline, 120, "headline", false));
        card.setRegion(cleanText(region, 80, "region", true));
        card.setSpeciesTags(cleanTagList(speciesTags, "speciesTags"));
        card.setInterestTags(cleanTagList(interestTags, "interestTags"));
        card.setFrequentConventions(cleanTagList(frequentConventions, "frequentConventions"));
        card.setExternalContactHint(cleanText(externalContactHint, 200, "externalContactHint", true));
        card.setMutualOnlyContact(mutualOnlyContact);
        card.setCreatedAt(now);
        card.setExpiresAt(now.plusDays(effectiveDays));
        socialCardMapper.insert(card);
        return card;
    }

    public List<SocialCard> listActiveSocialCards(Long viewerUserId) {
        List<SocialCard> cards = socialCardMapper.selectList(new LambdaQueryWrapper<SocialCard>()
                .gt(SocialCard::getExpiresAt, OffsetDateTime.now())
                .orderByDesc(SocialCard::getCreatedAt)
                .last("LIMIT 100"));
        for (SocialCard c : cards) {
            if (Boolean.TRUE.equals(c.getMutualOnlyContact())
                    && (viewerUserId == null || !viewerUserId.equals(c.getUserId()))) {
                boolean mutual = viewerUserId != null
                        && userFollowMapper != null
                        && userFollowMapper.isFollowing(viewerUserId, c.getUserId())
                        && userFollowMapper.isFollowing(c.getUserId(), viewerUserId);
                if (!mutual) {
                    c.setExternalContactHint("");
                }
            }
        }
        return cards;
    }

    // 8. Content Warning / Spoiler Tags & User Preferences
    @Transactional
    public List<String> setArtworkWarnings(Long artworkId, List<String> tags) {
        return setArtworkWarnings(artworkId, tags, null, null);
    }

    @Transactional
    public List<String> setArtworkWarnings(Long artworkId, List<String> tags, Long operatorId, String operatorRole) {
        if (artworkMapper != null) {
            Artwork artwork = artworkId == null ? null : artworkMapper.selectById(artworkId);
            if (artwork == null || artwork.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
            }
            boolean privileged = operatorRole != null && PRIVILEGED_ROLES.contains(operatorRole.toUpperCase(Locale.ROOT));
            if (!privileged && (operatorId == null || !Objects.equals(operatorId, artwork.getAuthorUserId()))) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Only the artwork author or a moderator can set content warnings");
            }
        }
        if (tags != null && tags.size() > 20) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many content warning tags");
        }
        Set<String> allowed = new HashSet<>();
        for (String t : configService.getCsvList("engagement.cw.allowed_tags")) {
            if (t != null && !t.isBlank()) allowed.add(t.trim().toUpperCase(Locale.ROOT));
        }
        cwMapper.delete(new LambdaQueryWrapper<ArtworkContentWarning>().eq(ArtworkContentWarning::getArtworkId, artworkId));
        List<String> saved = new ArrayList<>();
        if (tags != null) {
            OffsetDateTime now = OffsetDateTime.now();
            for (String raw : tags) {
                if (raw == null || raw.isBlank()) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Content warning tag must not be blank");
                }
                String tag = raw.trim().toUpperCase(Locale.ROOT);
                if (tag.length() > 48 || !allowed.contains(tag)) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported content warning tag: " + tag);
                }
                if (saved.contains(tag)) continue;
                ArtworkContentWarning row = new ArtworkContentWarning();
                row.setArtworkId(artworkId);
                row.setCwTag(tag);
                row.setCreatedAt(now);
                cwMapper.insert(row);
                saved.add(tag);
            }
        }
        return saved;
    }

    public List<String> getArtworkWarnings(Long artworkId) {
        return cwMapper.selectList(new LambdaQueryWrapper<ArtworkContentWarning>()
                        .eq(ArtworkContentWarning::getArtworkId, artworkId))
                .stream().map(ArtworkContentWarning::getCwTag).toList();
    }

    @Transactional
    public UserCwPreference setUserCwPreference(Long userId, String cwTag, String action) {
        if (cwTag == null || cwTag.isBlank() || action == null || action.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "cwTag and action are required");
        }
        String tag = cwTag.trim().toUpperCase(Locale.ROOT);
        if (tag.length() > 48) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "cwTag is too long");
        }
        Set<String> allowed = new HashSet<>();
        for (String t : configService.getCsvList("engagement.cw.allowed_tags")) {
            if (t != null && !t.isBlank()) allowed.add(t.trim().toUpperCase(Locale.ROOT));
        }
        if (!allowed.isEmpty() && !allowed.contains(tag)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported content warning tag");
        }
        String act = action.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("SHOW", "BLUR", "HIDE").contains(act)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "CW action must be SHOW, BLUR, or HIDE");
        }
        UserCwPreference existing = cwPrefMapper.selectOne(new LambdaQueryWrapper<UserCwPreference>()
                .eq(UserCwPreference::getUserId, userId)
                .eq(UserCwPreference::getCwTag, tag)
                .last("LIMIT 1"));
        if (existing == null) {
            UserCwPreference row = new UserCwPreference();
            row.setUserId(userId);
            row.setCwTag(tag);
            row.setAction(act);
            row.setUpdatedAt(OffsetDateTime.now());
            cwPrefMapper.insert(row);
            return row;
        }
        existing.setAction(act);
        existing.setUpdatedAt(OffsetDateTime.now());
        cwPrefMapper.updateById(existing);
        return existing;
    }

    public List<UserCwPreference> listUserCwPreferences(Long userId) {
        return cwPrefMapper.selectList(new LambdaQueryWrapper<UserCwPreference>()
                .eq(UserCwPreference::getUserId, userId)
                .last("LIMIT 200"));
    }

    private String normalizeTargetType(String targetType) {
        if (targetType == null || targetType.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "targetType is required");
        }
        String type = targetType.trim().toUpperCase(Locale.ROOT);
        if (!GUESTBOOK_TARGET_TYPES.contains(type)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported guestbook targetType");
        }
        return type;
    }

    private void assertGuestbookTargetVisible(String targetType, Long targetId, Long viewerId, String viewerRole) {
        if ("USER".equals(targetType) && userMapper != null) {
            User user = userMapper.selectById(targetId);
            if (user == null || user.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
            }
            return;
        }
        if ("FURSONA".equals(targetType) && fursonaMapper != null) {
            Fursona fursona = fursonaMapper.selectById(targetId);
            if (fursona == null || fursona.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
            }
            if (abac != null) {
                abac.assertCanView(viewerId, viewerRole, fursona.getOwnerUserId(), fursona.getVisibility(), null);
            }
        }
    }

    private boolean isGuestbookTargetOwner(GuestbookEntry entry, Long userId) {
        if (userId == null || entry.getTargetId() == null || entry.getTargetType() == null) {
            return false;
        }
        if ("USER".equalsIgnoreCase(entry.getTargetType())) {
            return Objects.equals(entry.getTargetId(), userId);
        }
        if ("FURSONA".equalsIgnoreCase(entry.getTargetType()) && fursonaMapper != null) {
            Fursona fursona = fursonaMapper.selectById(entry.getTargetId());
            return fursona != null && Objects.equals(fursona.getOwnerUserId(), userId);
        }
        return false;
    }

    private String cleanText(String input, int maxLength, String field, boolean allowEmpty) {
        String raw = input == null ? "" : input;
        String cleaned = safety != null ? safety.sanitizePlainText(raw) : raw;
        cleaned = cleaned.trim();
        if (!allowEmpty && cleaned.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " is required");
        }
        if (cleaned.length() > maxLength) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " exceeds maximum length");
        }
        if (!cleaned.isEmpty() && safety != null) {
            ContentSafetyGateway.SafetyCheckResult check = safety.checkText(cleaned);
            if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
                throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
            }
        }
        return cleaned;
    }

    private List<String> cleanTagList(List<String> tags, String field) {
        if (tags == null) {
            return List.of();
        }
        if (tags.size() > 10) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " has too many tags");
        }
        List<String> cleaned = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String raw : tags) {
            String tag = cleanText(raw, 32, field + " tag", false).toUpperCase(Locale.ROOT);
            if (seen.add(tag)) {
                cleaned.add(tag);
            }
        }
        return cleaned;
    }
}