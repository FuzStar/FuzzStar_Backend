package com.fuzstar.backend.community.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.CursorPage;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.community.controller.CommunityEngagementController;
import com.fuzstar.backend.community.mapper.AnnouncementAckMapper;
import com.fuzstar.backend.community.mapper.AnnouncementMapper;
import com.fuzstar.backend.community.mapper.CommunityBadgeMapper;
import com.fuzstar.backend.community.mapper.UserBadgeMapper;
import com.fuzstar.backend.community.model.Announcement;
import com.fuzstar.backend.community.model.AnnouncementAck;
import com.fuzstar.backend.community.model.CommunityBadge;
import com.fuzstar.backend.community.model.UserBadge;
import com.fuzstar.backend.gallery.mapper.ArtworkCoauthorMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkCoauthor;
import com.fuzstar.backend.growth.controller.CreatorVerificationController;
import com.fuzstar.backend.growth.service.CreatorVerificationService;
import com.fuzstar.backend.identity.mapper.UserBlockMapper;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import com.fuzstar.backend.social.mapper.UserMutedFilterMapper;
import com.fuzstar.backend.social.model.UserMutedFilter;
import com.fuzstar.backend.social.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class CommunityEngagementService {

    private final ArtworkMapper artworkMapper;
    private final ArtworkCoauthorMapper coauthorMapper;
    private final UserFollowMapper followMapper;
    private final UserBlockMapper blockMapper;
    private final UserMutedFilterMapper mutedFilterMapper;
    private final CommunityBadgeMapper badgeMapper;
    private final UserBadgeMapper userBadgeMapper;
    private final AnnouncementMapper announcementMapper;
    private final AnnouncementAckMapper announcementAckMapper;
    private final NotificationService notificationService;
    private final AbacPolicyEngine abac;
    @Autowired(required = false)
    private CreatorVerificationService creatorVerificationService;

    public CommunityEngagementService(ArtworkMapper artworkMapper,
                                      ArtworkCoauthorMapper coauthorMapper,
                                      UserFollowMapper followMapper,
                                      UserBlockMapper blockMapper,
                                      UserMutedFilterMapper mutedFilterMapper,
                                      CommunityBadgeMapper badgeMapper,
                                      UserBadgeMapper userBadgeMapper,
                                      AnnouncementMapper announcementMapper,
                                      AnnouncementAckMapper announcementAckMapper,
                                      NotificationService notificationService,
                                      AbacPolicyEngine abac) {
        this.artworkMapper = artworkMapper;
        this.coauthorMapper = coauthorMapper;
        this.followMapper = followMapper;
        this.blockMapper = blockMapper;
        this.mutedFilterMapper = mutedFilterMapper;
        this.badgeMapper = badgeMapper;
        this.userBadgeMapper = userBadgeMapper;
        this.announcementMapper = announcementMapper;
        this.announcementAckMapper = announcementAckMapper;
        this.notificationService = notificationService;
        this.abac = abac;
    }

    public CursorPage<Artwork> followingFeed(Long userId, Long cursor, int limit) {
        List<Long> followees = followMapper.findFolloweeIds(userId);
        if (followees == null || followees.isEmpty()) {
            return CursorPage.of(List.of(), null, false);
        }
        List<Long> blocked = blockMapper.findBlockedIds(userId);
        List<Long> allowed = blocked == null || blocked.isEmpty()
                ? followees
                : followees.stream().filter(id -> !blocked.contains(id)).toList();
        if (allowed.isEmpty()) {
            return CursorPage.of(List.of(), null, false);
        }
        int safeLimit = Math.max(1, Math.min(50, limit));
        List<Artwork> rows = artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .in(Artwork::getAuthorUserId, allowed)
                .in(Artwork::getVisibility, List.of("PUBLIC", "FOLLOWERS_ONLY"))
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .lt(cursor != null, Artwork::getId, cursor)
                .orderByDesc(Artwork::getId)
                .last("LIMIT " + (safeLimit + 1)));
        boolean hasMore = rows.size() > safeLimit;
        List<Artwork> page = hasMore ? rows.subList(0, safeLimit) : rows;
        Long rawLastId = page.isEmpty() ? null : page.get(page.size() - 1).getId();
        List<UserMutedFilter> muted = mutedFilterMapper.selectList(new LambdaQueryWrapper<UserMutedFilter>()
                .eq(UserMutedFilter::getUserId, userId));
        if (muted != null && !muted.isEmpty()) {
            page = page.stream().filter(a -> !isMuted(a, muted)).toList();
        }
        String nextCursor = (hasMore && rawLastId != null) ? String.valueOf(rawLastId) : null;
        return CursorPage.of(page, nextCursor, hasMore);
    }

    public ArtworkCoauthor inviteCoauthor(Long artworkId, Long actorId, Long targetUserId, String roleLabel) {
        Artwork artwork = artworkMapper.selectById(artworkId);
        if (artwork == null || artwork.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!artwork.getAuthorUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only artwork owner can invite co-authors");
        }
        if (targetUserId.equals(actorId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Cannot invite yourself as co-author");
        }
        abac.assertNotBlocked(actorId, targetUserId);

        ArtworkCoauthor existing = coauthorMapper.selectOne(new LambdaQueryWrapper<ArtworkCoauthor>()
                .eq(ArtworkCoauthor::getArtworkId, artworkId)
                .eq(ArtworkCoauthor::getUserId, targetUserId));
        if (existing != null) {
            return existing;
        }
        ArtworkCoauthor c = new ArtworkCoauthor();
        c.setArtworkId(artworkId);
        c.setUserId(targetUserId);
        c.setRoleLabel(roleLabel == null || roleLabel.isBlank() ? "CO_AUTHOR" : roleLabel.trim());
        c.setStatus("PENDING");
        c.setInvitedBy(actorId);
        c.setCreatedAt(OffsetDateTime.now());
        coauthorMapper.insert(c);

        notificationService.notifyUser(targetUserId, actorId,
                "COAUTHOR_INVITE", "ARTWORK_COAUTHOR", c.getId(),
                Map.of("artworkId", artworkId, "roleLabel", c.getRoleLabel()));
        return c;
    }

    public ArtworkCoauthor reviewCoauthor(Long id, Long actorId, boolean approve) {
        ArtworkCoauthor c = coauthorMapper.selectById(id);
        if (c == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Co-author invite not found");
        }
        if (!c.getUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only invited co-author can review");
        }
        if (!"PENDING".equals(c.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Co-author invite already reviewed");
        }
        c.setStatus(approve ? "APPROVED" : "REJECTED");
        c.setReviewedAt(OffsetDateTime.now());
        coauthorMapper.updateById(c);
        if (notificationService != null) {
            Artwork artwork = artworkMapper.selectById(c.getArtworkId());
            if (artwork != null && !actorId.equals(artwork.getAuthorUserId())) {
                notificationService.notifyUser(artwork.getAuthorUserId(), actorId,
                        approve ? "COAUTHOR_APPROVED" : "COAUTHOR_REJECTED",
                        "ARTWORK", c.getArtworkId(), Map.of("coauthorId", c.getId()));
            }
        }
        return c;
    }

    public List<ArtworkCoauthor> listCoauthors(Long artworkId, Long viewerId, String role) {
        Artwork artwork = artworkMapper.selectById(artworkId);
        if (artwork == null || artwork.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        abac.assertCanViewArtwork(viewerId, role, artwork.getAuthorUserId(), artwork.getVisibility(),
                artwork.getModerationStatus(), artwork.getPublishStatus());
        return coauthorMapper.selectList(new LambdaQueryWrapper<ArtworkCoauthor>()
                .eq(ArtworkCoauthor::getArtworkId, artworkId)
                .eq(ArtworkCoauthor::getStatus, "APPROVED")
                .orderByAsc(ArtworkCoauthor::getCreatedAt));
    }

    public List<CommunityBadge> listBadges() {
        return badgeMapper.selectList(new LambdaQueryWrapper<CommunityBadge>()
                .eq(CommunityBadge::getEnabled, true)
                .orderByAsc(CommunityBadge::getCode));
    }

    public List<CommunityEngagementController.PublicUserBadge> listUserBadges(Long userId) {
        return userBadgeMapper.selectList(new LambdaQueryWrapper<UserBadge>()
                        .eq(UserBadge::getUserId, userId)
                        .orderByDesc(UserBadge::getPinned)
                        .orderByDesc(UserBadge::getGrantedAt))
                .stream()
                .map(CommunityEngagementController::toPublicBadge)
                .toList();
    }

    public Map<String, Object> listAllBadges(Long userId) {
        List<CommunityEngagementController.PublicUserBadge> community = listUserBadges(userId);
        List<CreatorVerificationController.PublicCreatorBadge> creator = creatorVerificationService == null
                ? List.of()
                : creatorVerificationService.listApprovedBadges(userId).stream()
                .map(v -> new CreatorVerificationController.PublicCreatorBadge(
                        v.getId(), v.getUserId(), v.getCreatorType(),
                        v.getExternalPlatform(), v.getExternalProfileUrl(),
                        v.getStatus(), v.getReviewedAt()))
                .toList();
        return Map.of("communityBadges", community, "creatorBadges", creator);
    }

    public CommunityEngagementController.PublicUserBadge pinBadge(Long userId, Long badgeId, boolean pinned) {
        UserBadge ub = userBadgeMapper.selectOne(new LambdaQueryWrapper<UserBadge>()
                .eq(UserBadge::getUserId, userId)
                .eq(UserBadge::getBadgeId, badgeId));
        if (ub == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Badge not owned");
        }
        ub.setPinned(pinned);
        userBadgeMapper.updateById(ub);
        return CommunityEngagementController.toPublicBadge(ub);
    }

    public CommunityBadge createBadge(String code, String name, String description, String iconKey, String category) {
        CommunityBadge b = new CommunityBadge();
        b.setCode(code.trim().toUpperCase());
        b.setName(name.trim());
        b.setDescription(description == null ? "" : description.trim());
        b.setIconKey(iconKey == null ? "" : iconKey.trim());
        b.setCategory(category == null ? "COMMUNITY" : category.trim().toUpperCase());
        b.setEnabled(true);
        b.setCreatedAt(OffsetDateTime.now());
        badgeMapper.insert(b);
        return b;
    }

    public UserBadge grantBadge(Long userId, Long badgeId, Long granterId, String reason) {
        UserBadge existing = userBadgeMapper.selectOne(new LambdaQueryWrapper<UserBadge>()
                .eq(UserBadge::getUserId, userId)
                .eq(UserBadge::getBadgeId, badgeId));
        if (existing != null) {
            return existing;
        }
        UserBadge ub = new UserBadge();
        ub.setUserId(userId);
        ub.setBadgeId(badgeId);
        ub.setGrantedBy(granterId);
        ub.setGrantReason(reason == null ? "" : reason.trim());
        ub.setPinned(false);
        ub.setGrantedAt(OffsetDateTime.now());
        userBadgeMapper.insert(ub);
        if (notificationService != null) {
            notificationService.notifyUser(userId, granterId, "BADGE_GRANTED",
                    "BADGE", badgeId, Map.of("badgeId", badgeId));
        }
        return ub;
    }

    public List<Announcement> listAnnouncements(int limit) {
        int safe = Math.max(1, Math.min(50, limit));
        return announcementMapper.selectList(new LambdaQueryWrapper<Announcement>()
                .eq(Announcement::getPublished, true)
                .orderByDesc(Announcement::getPinned)
                .orderByDesc(Announcement::getCreatedAt)
                .last("LIMIT " + safe));
    }

    public AnnouncementAck ackAnnouncement(Long id, Long userId) {
        Announcement a = announcementMapper.selectById(id);
        if (a == null || !Boolean.TRUE.equals(a.getPublished())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Announcement not found");
        }
        AnnouncementAck existing = announcementAckMapper.selectOne(new LambdaQueryWrapper<AnnouncementAck>()
                .eq(AnnouncementAck::getAnnouncementId, id)
                .eq(AnnouncementAck::getUserId, userId));
        if (existing != null) {
            return existing;
        }
        AnnouncementAck ack = new AnnouncementAck();
        ack.setAnnouncementId(id);
        ack.setUserId(userId);
        ack.setAckedAt(OffsetDateTime.now());
        announcementAckMapper.insert(ack);
        return ack;
    }

    public Announcement createAnnouncement(String title, String contentMarkdown, String category,
                                           Boolean pinned, Boolean requireAck, Boolean published, Long creatorId) {
        String cat = category == null ? "NOTICE" : category.trim().toUpperCase();
        if (!Set.of("NOTICE", "MAINTENANCE", "RULE_UPDATE").contains(cat)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid announcement category");
        }
        OffsetDateTime now = OffsetDateTime.now();
        Announcement a = new Announcement();
        a.setTitle(title.trim());
        a.setContentMarkdown(contentMarkdown == null ? "" : contentMarkdown);
        a.setCategory(cat);
        a.setPinned(Boolean.TRUE.equals(pinned));
        a.setRequireAck(Boolean.TRUE.equals(requireAck));
        a.setPublished(published == null || published);
        a.setCreatedBy(creatorId);
        a.setCreatedAt(now);
        a.setUpdatedAt(now);
        announcementMapper.insert(a);
        return a;
    }

    private boolean isMuted(Artwork a, List<UserMutedFilter> filters) {
        for (UserMutedFilter f : filters) {
            String val = f.getFilterValue() == null ? "" : f.getFilterValue().toLowerCase();
            if (val.isEmpty()) continue;
            if ("TAG".equals(f.getFilterType()) && a.getTags() != null
                    && a.getTags().stream().anyMatch(t -> t != null && t.equalsIgnoreCase(val))) {
                return true;
            }
            if ("KEYWORD".equals(f.getFilterType())) {
                String text = ((a.getTitle() == null ? "" : a.getTitle()) + " "
                        + (a.getDescription() == null ? "" : a.getDescription())).toLowerCase();
                if (text.contains(val)) return true;
            }
        }
        return false;
    }
}
