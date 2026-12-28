package com.fuzstar.backend.community.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.CursorPage;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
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
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import com.fuzstar.backend.social.mapper.UserMutedFilterMapper;
import com.fuzstar.backend.social.model.UserMutedFilter;
import com.fuzstar.backend.social.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@Tag(name = "Community Engagement (Following Feed, Co-Authors, Badges, Announcements)")
public class CommunityEngagementController {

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
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CreatorVerificationService creatorVerificationService;

    public CommunityEngagementController(ArtworkMapper artworkMapper,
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

    @GetMapping("/api/v1/feed/following")
    @Operation(summary = "Strictly chronological cursor-paginated feed from followed users (no recommendation algorithm)")
    public ApiResponse<CursorPage<Artwork>> followingFeed(
            @RequestParam(required = false) Long cursor,
            @RequestParam(defaultValue = "20") int limit,
            @AuthenticationPrincipal AuthPrincipal principal) {
        List<Long> followees = followMapper.findFolloweeIds(principal.userId());
        if (followees == null || followees.isEmpty()) {
            return ApiResponse.ok(CursorPage.of(List.of(), null, false));
        }
        List<Long> blocked = blockMapper.findBlockedIds(principal.userId());
        List<Long> allowed = blocked == null || blocked.isEmpty()
                ? followees
                : followees.stream().filter(id -> !blocked.contains(id)).toList();
        if (allowed.isEmpty()) {
            return ApiResponse.ok(CursorPage.of(List.of(), null, false));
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
                .eq(UserMutedFilter::getUserId, principal.userId()));
        if (muted != null && !muted.isEmpty()) {
            page = page.stream().filter(a -> !isMuted(a, muted)).toList();
        }
        String nextCursor = (hasMore && rawLastId != null) ? String.valueOf(rawLastId) : null;
        return ApiResponse.ok(CursorPage.of(page, nextCursor, hasMore));
    }

    @PostMapping("/api/v1/artworks/{artworkId}/coauthors")
    @Operation(summary = "Invite a co-author to an artwork (mutual attribution)")
    public ApiResponse<ArtworkCoauthor> inviteCoauthor(@PathVariable Long artworkId,
                                                       @Valid @RequestBody InviteCoauthorRequest req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork artwork = artworkMapper.selectById(artworkId);
        if (artwork == null || artwork.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!artwork.getAuthorUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only artwork owner can invite co-authors");
        }
        if (req.userId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Cannot invite yourself as co-author");
        }
        abac.assertNotBlocked(principal.userId(), req.userId());

        ArtworkCoauthor existing = coauthorMapper.selectOne(new LambdaQueryWrapper<ArtworkCoauthor>()
                .eq(ArtworkCoauthor::getArtworkId, artworkId)
                .eq(ArtworkCoauthor::getUserId, req.userId()));
        if (existing != null) {
            return ApiResponse.ok(existing);
        }
        ArtworkCoauthor c = new ArtworkCoauthor();
        c.setArtworkId(artworkId);
        c.setUserId(req.userId());
        c.setRoleLabel(req.roleLabel() == null || req.roleLabel().isBlank() ? "CO_AUTHOR" : req.roleLabel().trim());
        c.setStatus("PENDING");
        c.setInvitedBy(principal.userId());
        c.setCreatedAt(OffsetDateTime.now());
        coauthorMapper.insert(c);

        notificationService.notifyUser(req.userId(), principal.userId(),
                "COAUTHOR_INVITE", "ARTWORK_COAUTHOR", c.getId(),
                Map.of("artworkId", artworkId, "roleLabel", c.getRoleLabel()));
        return ApiResponse.ok(c);
    }

    @PostMapping("/api/v1/artworks/coauthors/{id}/review")
    @Operation(summary = "Co-author accepts or rejects mutual attribution invite")
    public ApiResponse<ArtworkCoauthor> reviewCoauthor(@PathVariable Long id,
                                                       @Valid @RequestBody ReviewBody req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        ArtworkCoauthor c = coauthorMapper.selectById(id);
        if (c == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Co-author invite not found");
        }
        if (!c.getUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only invited co-author can review");
        }
        if (!"PENDING".equals(c.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Co-author invite already reviewed");
        }
        c.setStatus(req.approve() ? "APPROVED" : "REJECTED");
        c.setReviewedAt(OffsetDateTime.now());
        coauthorMapper.updateById(c);
        if (notificationService != null) {
            Artwork artwork = artworkMapper.selectById(c.getArtworkId());
            if (artwork != null && !principal.userId().equals(artwork.getAuthorUserId())) {
                notificationService.notifyUser(artwork.getAuthorUserId(), principal.userId(),
                        req.approve() ? "COAUTHOR_APPROVED" : "COAUTHOR_REJECTED",
                        "ARTWORK", c.getArtworkId(), Map.of("coauthorId", c.getId()));
            }
        }
        return ApiResponse.ok(c);
    }

    @GetMapping("/api/v1/artworks/{artworkId}/coauthors")
    public ApiResponse<List<ArtworkCoauthor>> listCoauthors(@PathVariable Long artworkId,
                                                            @AuthenticationPrincipal AuthPrincipal principal) {
        Artwork artwork = artworkMapper.selectById(artworkId);
        if (artwork == null || artwork.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanViewArtwork(viewerId, role, artwork.getAuthorUserId(), artwork.getVisibility(),
                artwork.getModerationStatus(), artwork.getPublishStatus());
        return ApiResponse.ok(coauthorMapper.selectList(new LambdaQueryWrapper<ArtworkCoauthor>()
                .eq(ArtworkCoauthor::getArtworkId, artworkId)
                .eq(ArtworkCoauthor::getStatus, "APPROVED")
                .orderByAsc(ArtworkCoauthor::getCreatedAt)));
    }

    @GetMapping("/api/v1/badges")
    @RequireFeature(configKey = "feature.badges.enabled")
    public ApiResponse<List<CommunityBadge>> listBadges() {
        return ApiResponse.ok(badgeMapper.selectList(new LambdaQueryWrapper<CommunityBadge>()
                .eq(CommunityBadge::getEnabled, true)
                .orderByAsc(CommunityBadge::getCode)));
    }

    @GetMapping("/api/v1/users/{userId}/badges")
    @RequireFeature(configKey = "feature.badges.enabled")
    public ApiResponse<List<PublicUserBadge>> listUserBadges(@PathVariable Long userId) {
        return ApiResponse.ok(userBadgeMapper.selectList(new LambdaQueryWrapper<UserBadge>()
                .eq(UserBadge::getUserId, userId)
                .orderByDesc(UserBadge::getPinned)
                .orderByDesc(UserBadge::getGrantedAt))
                .stream()
                .map(CommunityEngagementController::toPublicBadge)
                .toList());
    }

    @GetMapping("/api/v1/users/{userId}/all-badges")
    @Operation(summary = "Unified public badges view combining community badges and approved creator verification badges")
    public ApiResponse<Map<String, Object>> listAllBadges(@PathVariable Long userId) {
        List<PublicUserBadge> community = listUserBadges(userId).data();
        List<CreatorVerificationController.PublicCreatorBadge> creator = creatorVerificationService == null
                ? List.of()
                : creatorVerificationService.listApprovedBadges(userId).stream()
                .map(v -> new CreatorVerificationController.PublicCreatorBadge(
                        v.getId(), v.getUserId(), v.getCreatorType(),
                        v.getExternalPlatform(), v.getExternalProfileUrl(),
                        v.getStatus(), v.getReviewedAt()))
                .toList();
        return ApiResponse.ok(Map.of("communityBadges", community, "creatorBadges", creator));
    }

    @PutMapping("/api/v1/users/me/badges/{badgeId}/pin")
    public ApiResponse<PublicUserBadge> pinBadge(@PathVariable Long badgeId,
                                                 @RequestParam boolean pinned,
                                                 @AuthenticationPrincipal AuthPrincipal principal) {
        UserBadge ub = userBadgeMapper.selectOne(new LambdaQueryWrapper<UserBadge>()
                .eq(UserBadge::getUserId, principal.userId())
                .eq(UserBadge::getBadgeId, badgeId));
        if (ub == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Badge not owned");
        }
        ub.setPinned(pinned);
        userBadgeMapper.updateById(ub);
        return ApiResponse.ok(toPublicBadge(ub));
    }

    public static PublicUserBadge toPublicBadge(UserBadge ub) {
        if (ub == null) return null;
        return new PublicUserBadge(ub.getId(), ub.getUserId(), ub.getBadgeId(),
                Boolean.TRUE.equals(ub.getPinned()), ub.getGrantedAt());
    }

    @PostMapping("/api/v1/admin/badges")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CommunityBadge> createBadge(@Valid @RequestBody CreateBadgeRequest req) {
        CommunityBadge b = new CommunityBadge();
        b.setCode(req.code().trim().toUpperCase());
        b.setName(req.name().trim());
        b.setDescription(req.description() == null ? "" : req.description().trim());
        b.setIconKey(req.iconKey() == null ? "" : req.iconKey().trim());
        b.setCategory(req.category() == null ? "COMMUNITY" : req.category().trim().toUpperCase());
        b.setEnabled(true);
        b.setCreatedAt(OffsetDateTime.now());
        badgeMapper.insert(b);
        return ApiResponse.ok(b);
    }

    @PostMapping("/api/v1/admin/badges/grant")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<UserBadge> grantBadge(@Valid @RequestBody GrantBadgeRequest req,
                                             @AuthenticationPrincipal AuthPrincipal principal) {
        UserBadge existing = userBadgeMapper.selectOne(new LambdaQueryWrapper<UserBadge>()
                .eq(UserBadge::getUserId, req.userId())
                .eq(UserBadge::getBadgeId, req.badgeId()));
        if (existing != null) {
            return ApiResponse.ok(existing);
        }
        UserBadge ub = new UserBadge();
        ub.setUserId(req.userId());
        ub.setBadgeId(req.badgeId());
        ub.setGrantedBy(principal.userId());
        ub.setGrantReason(req.reason() == null ? "" : req.reason().trim());
        ub.setPinned(false);
        ub.setGrantedAt(OffsetDateTime.now());
        userBadgeMapper.insert(ub);
        if (notificationService != null) {
            notificationService.notifyUser(req.userId(), principal.userId(), "BADGE_GRANTED",
                    "BADGE", req.badgeId(), Map.of("badgeId", req.badgeId()));
        }
        return ApiResponse.ok(ub);
    }

    @GetMapping("/api/v1/announcements")
    @RequireFeature(configKey = "feature.announcements.enabled")
    public ApiResponse<List<Announcement>> listAnnouncements(@RequestParam(defaultValue = "20") int limit) {
        int safe = Math.max(1, Math.min(50, limit));
        return ApiResponse.ok(announcementMapper.selectList(new LambdaQueryWrapper<Announcement>()
                .eq(Announcement::getPublished, true)
                .orderByDesc(Announcement::getPinned)
                .orderByDesc(Announcement::getCreatedAt)
                .last("LIMIT " + safe)));
    }

    @PostMapping("/api/v1/announcements/{id}/ack")
    public ApiResponse<AnnouncementAck> ackAnnouncement(@PathVariable Long id,
                                                        @AuthenticationPrincipal AuthPrincipal principal) {
        Announcement a = announcementMapper.selectById(id);
        if (a == null || !Boolean.TRUE.equals(a.getPublished())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Announcement not found");
        }
        AnnouncementAck existing = announcementAckMapper.selectOne(new LambdaQueryWrapper<AnnouncementAck>()
                .eq(AnnouncementAck::getAnnouncementId, id)
                .eq(AnnouncementAck::getUserId, principal.userId()));
        if (existing != null) {
            return ApiResponse.ok(existing);
        }
        AnnouncementAck ack = new AnnouncementAck();
        ack.setAnnouncementId(id);
        ack.setUserId(principal.userId());
        ack.setAckedAt(OffsetDateTime.now());
        announcementAckMapper.insert(ack);
        return ApiResponse.ok(ack);
    }

    @PostMapping("/api/v1/admin/announcements")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Announcement> createAnnouncement(@Valid @RequestBody CreateAnnouncementRequest req,
                                                        @AuthenticationPrincipal AuthPrincipal principal) {
        String cat = req.category() == null ? "NOTICE" : req.category().trim().toUpperCase();
        if (!Set.of("NOTICE", "MAINTENANCE", "RULE_UPDATE").contains(cat)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid announcement category");
        }
        OffsetDateTime now = OffsetDateTime.now();
        Announcement a = new Announcement();
        a.setTitle(req.title().trim());
        a.setContentMarkdown(req.contentMarkdown() == null ? "" : req.contentMarkdown());
        a.setCategory(cat);
        a.setPinned(Boolean.TRUE.equals(req.pinned()));
        a.setRequireAck(Boolean.TRUE.equals(req.requireAck()));
        a.setPublished(req.published() == null || req.published());
        a.setCreatedBy(principal.userId());
        a.setCreatedAt(now);
        a.setUpdatedAt(now);
        announcementMapper.insert(a);
        return ApiResponse.ok(a);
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

    public record InviteCoauthorRequest(@NotNull Long userId, String roleLabel) {}
    public record ReviewBody(@NotNull Boolean approve) {}
    public record CreateBadgeRequest(@NotBlank String code, @NotBlank String name, String description, String iconKey, String category) {}
    public record GrantBadgeRequest(@NotNull Long userId, @NotNull Long badgeId, String reason) {}
    public record CreateAnnouncementRequest(@NotBlank String title, String contentMarkdown, String category, Boolean pinned, Boolean requireAck, Boolean published) {}
    /** Public badge view: never expose moderator identity or internal grant reasons. */
    public record PublicUserBadge(Long id, Long userId, Long badgeId, Boolean pinned, OffsetDateTime grantedAt) {}
}
