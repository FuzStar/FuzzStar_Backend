package com.fuzstar.backend.ecosystem.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.ecosystem.mapper.*;
import com.fuzstar.backend.ecosystem.model.*;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Service
public class ClubsAndExchangeService {

    private static final Set<String> CLUB_CATEGORIES = Set.of("SPECIES", "CITY", "CONVENTION", "CRAFT", "PHOTO");

    private final CommunityClubMapper clubMapper;
    private final ClubMemberMapper memberMapper;
    private final ArtExchangeEventMapper eventMapper;
    private final ArtExchangeEntryMapper entryMapper;
    private final DynamicConfigService configService;

    @Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;
    @Autowired(required = false)
    private UserMapper userMapper;
    @Autowired(required = false)
    private FursonaMapper fursonaMapper;
    @Autowired(required = false)
    private ArtworkMapper artworkMapper;
    @Autowired(required = false)
    private AbacPolicyEngine abac;

    public ClubsAndExchangeService(CommunityClubMapper clubMapper,
                                   ClubMemberMapper memberMapper,
                                   ArtExchangeEventMapper eventMapper,
                                   ArtExchangeEntryMapper entryMapper,
                                   DynamicConfigService configService) {
        this.clubMapper = clubMapper;
        this.memberMapper = memberMapper;
        this.eventMapper = eventMapper;
        this.entryMapper = entryMapper;
        this.configService = configService;
    }

    @Transactional
    public CommunityClub createClub(String slug, String name, String description, String category, Long ownerId) {
        if (!configService.getBoolean("feature.clubs.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Community clubs are disabled");
        }
        String cleanSlug = cleanText(slug, 64, "slug", false).toLowerCase(Locale.ROOT);
        if (!cleanSlug.matches("^[a-z0-9-]{3,64}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "slug must match ^[a-z0-9-]{3,64}$");
        }
        String cleanName = cleanText(name, 120, "name", false);
        String cleanDescription = cleanText(description, 2000, "description", true);
        String cleanCategory = category == null || category.isBlank()
                ? "SPECIES" : category.trim().toUpperCase(Locale.ROOT);
        if (!CLUB_CATEGORIES.contains(cleanCategory)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported club category");
        }
        CommunityClub club = new CommunityClub();
        club.setSlug(cleanSlug);
        club.setName(cleanName);
        club.setDescription(cleanDescription);
        club.setCategory(cleanCategory);
        club.setOwnerId(ownerId);
        club.setMemberCount(1);
        club.setCreatedAt(OffsetDateTime.now());
        try {
            clubMapper.insert(club);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.CONFLICT, "Club slug already exists");
        }

        ClubMember owner = new ClubMember();
        owner.setClubId(club.getId());
        owner.setUserId(ownerId);
        owner.setRole("OWNER");
        owner.setJoinedAt(OffsetDateTime.now());
        memberMapper.insert(owner);
        return club;
    }

    public List<CommunityClub> listClubs(String category) {
        LambdaQueryWrapper<CommunityClub> q = new LambdaQueryWrapper<>();
        if (category != null && !category.isBlank()) {
            String cleanCategory = category.trim().toUpperCase(Locale.ROOT);
            if (!CLUB_CATEGORIES.contains(cleanCategory)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported club category");
            }
            q.eq(CommunityClub::getCategory, cleanCategory);
        }
        return clubMapper.selectList(q.orderByDesc(CommunityClub::getMemberCount).last("LIMIT 100"));
    }

    @Transactional
    public void joinClub(Long clubId, Long userId) {
        CommunityClub club = clubMapper.selectById(clubId);
        if (club == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Club not found");
        }
        Long existing = memberMapper.selectCount(new LambdaQueryWrapper<ClubMember>()
                .eq(ClubMember::getClubId, clubId)
                .eq(ClubMember::getUserId, userId));
        if (existing != null && existing > 0) {
            return;
        }
        ClubMember m = new ClubMember();
        m.setClubId(clubId);
        m.setUserId(userId);
        m.setRole("MEMBER");
        m.setJoinedAt(OffsetDateTime.now());
        try {
            memberMapper.insert(m);
        } catch (DuplicateKeyException e) {
            return;
        }
        clubMapper.update(null, new LambdaUpdateWrapper<CommunityClub>()
                .setSql("member_count = member_count + 1")
                .eq(CommunityClub::getId, clubId));
        club.setMemberCount((club.getMemberCount() == null ? 0 : club.getMemberCount()) + 1);
    }

    @Transactional
    public void leaveClub(Long clubId, Long userId) {
        ClubMember member = memberMapper.selectOne(new LambdaQueryWrapper<ClubMember>()
                .eq(ClubMember::getClubId, clubId)
                .eq(ClubMember::getUserId, userId)
                .last("LIMIT 1"));
        if (member == null) {
            return;
        }
        if ("OWNER".equalsIgnoreCase(member.getRole())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Club owner cannot leave; transfer ownership first");
        }
        int deleted = memberMapper.delete(new LambdaQueryWrapper<ClubMember>()
                .eq(ClubMember::getClubId, clubId)
                .eq(ClubMember::getUserId, userId));
        if (deleted > 0) {
            clubMapper.update(null, new LambdaUpdateWrapper<CommunityClub>()
                    .setSql("member_count = GREATEST(member_count - 1, 0)")
                    .eq(CommunityClub::getId, clubId));
        }
    }

    @Transactional
    public ArtExchangeEvent createExchangeEvent(String title, String theme, OffsetDateTime startsAt,
                                                OffsetDateTime endsAt, Long creatorId) {
        return createExchangeEvent(title, theme, startsAt, endsAt, creatorId, "USER");
    }

    @Transactional
    public ArtExchangeEvent createExchangeEvent(String title, String theme, OffsetDateTime startsAt,
                                                OffsetDateTime endsAt, Long creatorId, String creatorRole) {
        if (!configService.getBoolean("feature.art_exchange.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Art exchange events are disabled");
        }
        if (!"ADMIN".equalsIgnoreCase(creatorRole) && !"MODERATOR".equalsIgnoreCase(creatorRole)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only moderators can create art exchange events");
        }
        if (startsAt == null || endsAt == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "startsAt and endsAt are required");
        }
        if (!endsAt.isAfter(startsAt)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "endsAt must be after startsAt");
        }
        String cleanTitle = cleanText(title, 160, "title", false);
        String cleanTheme = cleanText(theme, 2000, "theme", true);
        assertSafe(cleanTitle + " " + cleanTheme);
        ArtExchangeEvent ev = new ArtExchangeEvent();
        ev.setTitle(cleanTitle);
        ev.setTheme(cleanTheme);
        ev.setStatus("OPEN");
        ev.setStartsAt(startsAt);
        ev.setEndsAt(endsAt);
        ev.setCreatedBy(creatorId);
        ev.setCreatedAt(OffsetDateTime.now());
        eventMapper.insert(ev);
        return ev;
    }

    public List<ArtExchangeEvent> listExchangeEvents() {
        return eventMapper.selectList(new LambdaQueryWrapper<ArtExchangeEvent>()
                .orderByDesc(ArtExchangeEvent::getStartsAt)
                .last("LIMIT 100"));
    }

    @Transactional
    public ArtExchangeEntry createExchangeEntry(Long eventId, Long artistId, Long targetUserId, Long targetFursonaId) {
        if (eventId == null || targetUserId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "eventId and targetUserId are required");
        }
        if (Objects.equals(artistId, targetUserId)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Cannot create an exchange entry for yourself");
        }
        ArtExchangeEvent event = eventMapper.selectById(eventId);
        if (event == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Art exchange event not found");
        }
        if (!"OPEN".equalsIgnoreCase(event.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Art exchange event is not open");
        }
        OffsetDateTime now = OffsetDateTime.now();
        if (event.getEndsAt() != null && event.getEndsAt().isBefore(now)) {
            throw new BusinessException(ErrorCode.CONFLICT, "Art exchange event has ended");
        }
        if (userMapper != null) {
            User target = userMapper.selectById(targetUserId);
            if (target == null || target.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Target user not found");
            }
        }
        if (targetFursonaId != null && fursonaMapper != null) {
            Fursona fursona = fursonaMapper.selectById(targetFursonaId);
            if (fursona == null || fursona.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Target fursona not found");
            }
            if (!Objects.equals(fursona.getOwnerUserId(), targetUserId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Target fursona does not belong to the target user");
            }
        }
        if (abac != null) {
            abac.assertNotBlocked(artistId, targetUserId);
        }
        ArtExchangeEntry entry = new ArtExchangeEntry();
        entry.setEventId(eventId);
        entry.setArtistId(artistId);
        entry.setTargetUserId(targetUserId);
        entry.setTargetFursonaId(targetFursonaId);
        entry.setStatus("ASSIGNED");
        entry.setCreatedAt(now);
        entryMapper.insert(entry);
        return entry;
    }

    @Transactional
    public ArtExchangeEntry completeExchangeEntry(Long entryId, Long artistId, Long artworkId) {
        ArtExchangeEntry entry = entryMapper.selectById(entryId);
        if (entry == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Exchange entry not found");
        }
        if (!Objects.equals(entry.getArtistId(), artistId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the assigned artist can complete this entry");
        }
        if (!"ASSIGNED".equalsIgnoreCase(entry.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Exchange entry is already " + entry.getStatus());
        }
        if (artworkId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "artworkId is required");
        }
        if (artworkMapper != null) {
            Artwork artwork = artworkMapper.selectById(artworkId);
            if (artwork == null || artwork.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
            }
            if (!Objects.equals(artwork.getAuthorUserId(), artistId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "You can only complete an exchange with your own artwork");
            }
        }
        entry.setArtworkId(artworkId);
        entry.setStatus("COMPLETED");
        entry.setCompletedAt(OffsetDateTime.now());
        entryMapper.updateById(entry);
        return entry;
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
        return cleaned;
    }

    private void assertSafe(String text) {
        if (text == null || text.isBlank() || safety == null) {
            return;
        }
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(text);
        if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
    }
}