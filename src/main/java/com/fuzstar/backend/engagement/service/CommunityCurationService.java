package com.fuzstar.backend.engagement.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.engagement.mapper.*;
import com.fuzstar.backend.engagement.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class CommunityCurationService {

    private final GuestbookEntryMapper guestbookMapper;
    private final CuratedCollectionMapper collectionMapper;
    private final CuratedCollectionItemMapper collectionItemMapper;
    private final SocialCardMapper socialCardMapper;
    private final ArtworkContentWarningMapper cwMapper;
    private final UserCwPreferenceMapper cwPrefMapper;
    private final DynamicConfigService configService;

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
        GuestbookEntry entry = new GuestbookEntry();
        entry.setTargetType(targetType.trim().toUpperCase(Locale.ROOT));
        entry.setTargetId(targetId);
        entry.setAuthorId(authorId);
        entry.setContent(content.trim());
        entry.setPinned(false);
        entry.setCreatedAt(OffsetDateTime.now());
        guestbookMapper.insert(entry);
        return entry;
    }

    public List<GuestbookEntry> listGuestbook(String targetType, Long targetId) {
        return guestbookMapper.selectList(new LambdaQueryWrapper<GuestbookEntry>()
                .eq(GuestbookEntry::getTargetType, targetType.trim().toUpperCase(Locale.ROOT))
                .eq(GuestbookEntry::getTargetId, targetId)
                .isNull(GuestbookEntry::getDeletedAt)
                .orderByDesc(GuestbookEntry::getPinned)
                .orderByDesc(GuestbookEntry::getCreatedAt));
    }

    @Transactional
    public void deleteGuestbook(Long entryId, Long operatorId) {
        GuestbookEntry entry = guestbookMapper.selectById(entryId);
        if (entry == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Guestbook entry not found");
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
        OffsetDateTime now = OffsetDateTime.now();
        CuratedCollection col = new CuratedCollection();
        col.setOwnerId(ownerId);
        col.setTitle(title.trim());
        col.setDescription(description == null ? "" : description.trim());
        col.setVisibility("PRIVATE".equalsIgnoreCase(visibility) ? "PRIVATE" : "PUBLIC");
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
        if (!col.getOwnerId().equals(ownerId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the collection owner can curate items");
        }
        CuratedCollectionItem item = new CuratedCollectionItem();
        item.setCollectionId(collectionId);
        item.setArtworkId(artworkId);
        item.setCuratorNote(note == null ? "" : note.trim());
        item.setSortOrder(sortOrder);
        item.setAddedAt(OffsetDateTime.now());
        collectionItemMapper.insert(item);
        return item;
    }

    public List<CuratedCollection> listPublicCollections() {
        return collectionMapper.selectList(new LambdaQueryWrapper<CuratedCollection>()
                .eq(CuratedCollection::getVisibility, "PUBLIC")
                .orderByDesc(CuratedCollection::getCreatedAt));
    }

    public List<CuratedCollectionItem> listCollectionItems(Long collectionId) {
        return collectionItemMapper.selectList(new LambdaQueryWrapper<CuratedCollectionItem>()
                .eq(CuratedCollectionItem::getCollectionId, collectionId)
                .orderByAsc(CuratedCollectionItem::getSortOrder));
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
        card.setHeadline(headline.trim());
        card.setRegion(region == null ? "" : region.trim());
        card.setSpeciesTags(speciesTags == null ? List.of() : speciesTags);
        card.setInterestTags(interestTags == null ? List.of() : interestTags);
        card.setFrequentConventions(frequentConventions == null ? List.of() : frequentConventions);
        card.setExternalContactHint(externalContactHint == null ? "" : externalContactHint.trim());
        card.setMutualOnlyContact(mutualOnlyContact);
        card.setCreatedAt(now);
        card.setExpiresAt(now.plusDays(effectiveDays));
        socialCardMapper.insert(card);
        return card;
    }

    public List<SocialCard> listActiveSocialCards(Long viewerUserId) {
        List<SocialCard> cards = socialCardMapper.selectList(new LambdaQueryWrapper<SocialCard>()
                .gt(SocialCard::getExpiresAt, OffsetDateTime.now())
                .orderByDesc(SocialCard::getCreatedAt));
        for (SocialCard c : cards) {
            if (Boolean.TRUE.equals(c.getMutualOnlyContact())
                    && (viewerUserId == null || !viewerUserId.equals(c.getUserId()))) {
                c.setExternalContactHint("");
            }
        }
        return cards;
    }

    // 8. Content Warning / Spoiler Tags & User Preferences
    @Transactional
    public List<String> setArtworkWarnings(Long artworkId, List<String> tags) {
        Set<String> allowed = new HashSet<>();
        for (String t : configService.getCsvList("engagement.cw.allowed_tags")) {
            if (t != null && !t.isBlank()) allowed.add(t.trim().toUpperCase(Locale.ROOT));
        }
        cwMapper.delete(new LambdaQueryWrapper<ArtworkContentWarning>().eq(ArtworkContentWarning::getArtworkId, artworkId));
        List<String> saved = new ArrayList<>();
        if (tags != null) {
            OffsetDateTime now = OffsetDateTime.now();
            for (String raw : tags) {
                String tag = raw.trim().toUpperCase(Locale.ROOT);
                if (!allowed.contains(tag)) {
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
        String tag = cwTag.trim().toUpperCase(Locale.ROOT);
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
                .eq(UserCwPreference::getUserId, userId));
    }
}
