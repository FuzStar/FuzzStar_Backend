package com.fuzstar.backend.community.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.CursorPage;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.community.model.Announcement;
import com.fuzstar.backend.community.model.AnnouncementAck;
import com.fuzstar.backend.community.model.CommunityBadge;
import com.fuzstar.backend.community.model.UserBadge;
import com.fuzstar.backend.community.service.CommunityEngagementService;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkCoauthor;
import com.fuzstar.backend.security.auth.AuthPrincipal;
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

@RestController
@Tag(name = "Community Engagement (Following Feed, Co-Authors, Badges, Announcements)")
public class CommunityEngagementController {

    private final CommunityEngagementService service;

    public CommunityEngagementController(CommunityEngagementService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/feed/following")
    @Operation(summary = "Strictly chronological cursor-paginated feed from followed users (no recommendation algorithm)")
    public ApiResponse<CursorPage<Artwork>> followingFeed(
            @RequestParam(required = false) Long cursor,
            @RequestParam(defaultValue = "20") int limit,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.followingFeed(principal.userId(), cursor, limit));
    }

    @PostMapping("/api/v1/artworks/{artworkId}/coauthors")
    @Operation(summary = "Invite a co-author to an artwork (mutual attribution)")
    public ApiResponse<ArtworkCoauthor> inviteCoauthor(@PathVariable Long artworkId,
                                                       @Valid @RequestBody InviteCoauthorRequest req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.inviteCoauthor(artworkId, principal.userId(), req.userId(), req.roleLabel()));
    }

    @PostMapping("/api/v1/artworks/coauthors/{id}/review")
    @Operation(summary = "Co-author accepts or rejects mutual attribution invite")
    public ApiResponse<ArtworkCoauthor> reviewCoauthor(@PathVariable Long id,
                                                       @Valid @RequestBody ReviewBody req,
                                                       @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.reviewCoauthor(id, principal.userId(), Boolean.TRUE.equals(req.approve())));
    }

    @GetMapping("/api/v1/artworks/{artworkId}/coauthors")
    public ApiResponse<List<ArtworkCoauthor>> listCoauthors(@PathVariable Long artworkId,
                                                            @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        return ApiResponse.ok(service.listCoauthors(artworkId, viewerId, role));
    }

    @GetMapping("/api/v1/badges")
    @RequireFeature(configKey = "feature.badges.enabled")
    public ApiResponse<List<CommunityBadge>> listBadges() {
        return ApiResponse.ok(service.listBadges());
    }

    @GetMapping("/api/v1/users/{userId}/badges")
    @RequireFeature(configKey = "feature.badges.enabled")
    public ApiResponse<List<PublicUserBadge>> listUserBadges(@PathVariable Long userId) {
        return ApiResponse.ok(service.listUserBadges(userId));
    }

    @GetMapping("/api/v1/users/{userId}/all-badges")
    @Operation(summary = "Unified public badges view combining community badges and approved creator verification badges")
    public ApiResponse<Map<String, Object>> listAllBadges(@PathVariable Long userId) {
        return ApiResponse.ok(service.listAllBadges(userId));
    }

    @PutMapping("/api/v1/users/me/badges/{badgeId}/pin")
    public ApiResponse<PublicUserBadge> pinBadge(@PathVariable Long badgeId,
                                                 @RequestParam boolean pinned,
                                                 @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.pinBadge(principal.userId(), badgeId, pinned));
    }

    public static PublicUserBadge toPublicBadge(UserBadge ub) {
        if (ub == null) return null;
        return new PublicUserBadge(ub.getId(), ub.getUserId(), ub.getBadgeId(),
                Boolean.TRUE.equals(ub.getPinned()), ub.getGrantedAt());
    }

    @PostMapping("/api/v1/admin/badges")
    @PreAuthorize("@rbac.hasPerm('badge:grant')")
    public ApiResponse<CommunityBadge> createBadge(@Valid @RequestBody CreateBadgeRequest req) {
        return ApiResponse.ok(service.createBadge(req.code(), req.name(), req.description(), req.iconKey(), req.category()));
    }

    @PostMapping("/api/v1/admin/badges/grant")
    @PreAuthorize("@rbac.hasPerm('badge:grant') or hasRole('MODERATOR')")
    public ApiResponse<UserBadge> grantBadge(@Valid @RequestBody GrantBadgeRequest req,
                                             @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.grantBadge(req.userId(), req.badgeId(), principal.userId(), req.reason()));
    }

    @GetMapping("/api/v1/announcements")
    @RequireFeature(configKey = "feature.announcements.enabled")
    public ApiResponse<List<Announcement>> listAnnouncements(@RequestParam(defaultValue = "20") int limit) {
        return ApiResponse.ok(service.listAnnouncements(limit));
    }

    @PostMapping("/api/v1/announcements/{id}/ack")
    public ApiResponse<AnnouncementAck> ackAnnouncement(@PathVariable Long id,
                                                        @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.ackAnnouncement(id, principal.userId()));
    }

    @PostMapping("/api/v1/admin/announcements")
    @PreAuthorize("@rbac.hasPerm('community:manage') and hasRole('ADMIN')")
    public ApiResponse<Announcement> createAnnouncement(@Valid @RequestBody CreateAnnouncementRequest req,
                                                        @AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(service.createAnnouncement(
                req.title(), req.contentMarkdown(), req.category(),
                req.pinned(), req.requireAck(), req.published(), principal.userId()));
    }

    public record InviteCoauthorRequest(@NotNull Long userId, String roleLabel) {}
    public record ReviewBody(@NotNull Boolean approve) {}
    public record CreateBadgeRequest(@NotBlank String code, @NotBlank String name, String description, String iconKey, String category) {}
    public record GrantBadgeRequest(@NotNull Long userId, @NotNull Long badgeId, String reason) {}
    public record CreateAnnouncementRequest(@NotBlank String title, String contentMarkdown, String category, Boolean pinned, Boolean requireAck, Boolean published) {}
    /** Public badge view: never expose moderator identity or internal grant reasons. */
    public record PublicUserBadge(Long id, Long userId, Long badgeId, Boolean pinned, OffsetDateTime grantedAt) {}
}
