package com.fuzstar.backend.ecosystem.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.ecosystem.mapper.*;
import com.fuzstar.backend.ecosystem.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class ClubsAndExchangeService {

    private final CommunityClubMapper clubMapper;
    private final ClubMemberMapper memberMapper;
    private final ArtExchangeEventMapper eventMapper;
    private final ArtExchangeEntryMapper entryMapper;
    private final DynamicConfigService configService;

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
        CommunityClub club = new CommunityClub();
        club.setSlug(slug.trim().toLowerCase(Locale.ROOT));
        club.setName(name.trim());
        club.setDescription(description == null ? "" : description.trim());
        club.setCategory(category == null || category.isBlank() ? "SPECIES" : category.trim().toUpperCase(Locale.ROOT));
        club.setOwnerId(ownerId);
        club.setMemberCount(1);
        club.setCreatedAt(OffsetDateTime.now());
        clubMapper.insert(club);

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
            q.eq(CommunityClub::getCategory, category.trim().toUpperCase(Locale.ROOT));
        }
        return clubMapper.selectList(q.orderByDesc(CommunityClub::getMemberCount));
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
        memberMapper.insert(m);

        club.setMemberCount((club.getMemberCount() == null ? 0 : club.getMemberCount()) + 1);
        clubMapper.updateById(club);
    }

    @Transactional
    public void leaveClub(Long clubId, Long userId) {
        int deleted = memberMapper.delete(new LambdaQueryWrapper<ClubMember>()
                .eq(ClubMember::getClubId, clubId)
                .eq(ClubMember::getUserId, userId));
        if (deleted > 0) {
            CommunityClub club = clubMapper.selectById(clubId);
            if (club != null && club.getMemberCount() != null && club.getMemberCount() > 0) {
                club.setMemberCount(club.getMemberCount() - 1);
                clubMapper.updateById(club);
            }
        }
    }

    @Transactional
    public ArtExchangeEvent createExchangeEvent(String title, String theme, OffsetDateTime startsAt,
                                                OffsetDateTime endsAt, Long creatorId) {
        if (!configService.getBoolean("feature.art_exchange.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Art exchange events are disabled");
        }
        ArtExchangeEvent ev = new ArtExchangeEvent();
        ev.setTitle(title.trim());
        ev.setTheme(theme == null ? "" : theme.trim());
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
                .orderByDesc(ArtExchangeEvent::getStartsAt));
    }

    @Transactional
    public ArtExchangeEntry createExchangeEntry(Long eventId, Long artistId, Long targetUserId, Long targetFursonaId) {
        ArtExchangeEntry entry = new ArtExchangeEntry();
        entry.setEventId(eventId);
        entry.setArtistId(artistId);
        entry.setTargetUserId(targetUserId);
        entry.setTargetFursonaId(targetFursonaId);
        entry.setStatus("ASSIGNED");
        entry.setCreatedAt(OffsetDateTime.now());
        entryMapper.insert(entry);
        return entry;
    }

    @Transactional
    public ArtExchangeEntry completeExchangeEntry(Long entryId, Long artistId, Long artworkId) {
        ArtExchangeEntry entry = entryMapper.selectById(entryId);
        if (entry == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Exchange entry not found");
        }
        if (!entry.getArtistId().equals(artistId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the assigned artist can complete this entry");
        }
        entry.setArtworkId(artworkId);
        entry.setStatus("COMPLETED");
        entry.setCompletedAt(OffsetDateTime.now());
        entryMapper.updateById(entry);
        return entry;
    }
}
