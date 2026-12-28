package com.fuzstar.backend.platform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.community.mapper.CommunityBadgeMapper;
import com.fuzstar.backend.community.mapper.UserBadgeMapper;
import com.fuzstar.backend.community.model.CommunityBadge;
import com.fuzstar.backend.community.model.UserBadge;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.growth.model.CreatorVerification;
import com.fuzstar.backend.growth.service.CreatorVerificationService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.platform.mapper.FursonaAltFormMapper;
import com.fuzstar.backend.platform.mapper.UserProfileShowcaseMapper;
import com.fuzstar.backend.platform.model.FursonaAltForm;
import com.fuzstar.backend.platform.model.UserProfileShowcase;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/profile-showcase")
@Tag(name = "Profile Showcase & Fursona Alternate Forms")
public class ProfileAndFormsController {

    private final FursonaAltFormMapper formMapper;
    private final UserProfileShowcaseMapper showcaseMapper;
    private final FursonaMapper fursonaMapper;
    @Autowired(required = false)
    private AbacPolicyEngine abacPolicyEngine;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;
    @Autowired(required = false)
    private ArtworkMapper artworkMapper;
    @Autowired(required = false)
    private UserMapper userMapper;
    @Autowired(required = false)
    private UserPrivacySettingMapper privacyMapper;
    @Autowired(required = false)
    private UserBadgeMapper userBadgeMapper;
    @Autowired(required = false)
    private CommunityBadgeMapper communityBadgeMapper;
    @Autowired(required = false)
    private CreatorVerificationService creatorVerificationService;

    void setArtworkMapper(ArtworkMapper artworkMapper) {
        this.artworkMapper = artworkMapper;
    }

    public ProfileAndFormsController(FursonaAltFormMapper formMapper,
                                     UserProfileShowcaseMapper showcaseMapper,
                                     FursonaMapper fursonaMapper) {
        this.formMapper = formMapper;
        this.showcaseMapper = showcaseMapper;
        this.fursonaMapper = fursonaMapper;
    }

    @PostMapping("/fursonas/{fursonaId}/forms")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Add an alternate form / outfit tab to a fursona")
    public ApiResponse<FursonaAltForm> addForm(@AuthenticationPrincipal AuthPrincipal principal,
                                               @PathVariable Long fursonaId,
                                               @Valid @RequestBody FormRequest req) {
        Fursona fursona = fursonaMapper.selectById(fursonaId);
        if (fursona == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        if (!fursona.getOwnerUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the fursona owner can add alternate forms");
        }
        FursonaAltForm form = new FursonaAltForm();
        form.setFursonaId(fursonaId);
        form.setFormName(req.formName().trim());
        form.setDescription(req.description() == null ? "" : req.description().trim());
        if (req.refMediaId() != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(principal.userId(), req.refMediaId());
        }
        form.setRefMediaId(req.refMediaId());
        form.setSortOrder(req.sortOrder());
        form.setCreatedAt(OffsetDateTime.now());
        formMapper.insert(form);
        return ApiResponse.ok(form);
    }

    @GetMapping("/fursonas/{fursonaId}/forms")
    public ApiResponse<List<FursonaAltForm>> listForms(@AuthenticationPrincipal AuthPrincipal principal,
                                                       @PathVariable Long fursonaId) {
        Fursona fursona = fursonaMapper.selectById(fursonaId);
        if (fursona == null || fursona.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        if (abacPolicyEngine != null) {
            abacPolicyEngine.assertCanView(
                    principal == null ? null : principal.userId(),
                    principal == null ? null : principal.role(),
                    fursona.getOwnerUserId(), fursona.getVisibility(), "APPROVED");
        }
        return ApiResponse.ok(formMapper.selectList(new LambdaQueryWrapper<FursonaAltForm>()
                .eq(FursonaAltForm::getFursonaId, fursonaId)
                .orderByAsc(FursonaAltForm::getSortOrder)));
    }

    @PutMapping("/me")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Update current user's profile showcase (pinned artworks, badges, accent color)")
    public ApiResponse<UserProfileShowcase> updateMyShowcase(@AuthenticationPrincipal AuthPrincipal principal,
                                                             @RequestBody ShowcaseRequest req) {
        String accent = req.themeAccentHex() == null || req.themeAccentHex().isBlank() ? "#5B8DEF" : req.themeAccentHex().trim();
        if (!accent.matches("^#[0-9A-Fa-f]{6}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "themeAccentHex must be a #RRGGBB color");
        }
        List<Long> pinned = req.pinnedArtworkIds() == null ? List.of() : req.pinnedArtworkIds();
        if (pinned.size() > 6) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Maximum 6 pinned artworks allowed");
        }
        List<Long> distinctPinned = pinned.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (distinctPinned.size() != pinned.size() || distinctPinned.stream().anyMatch(id -> id <= 0)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "pinnedArtworkIds must contain unique positive IDs");
        }
        if (artworkMapper != null) {
            for (Long artworkId : distinctPinned) {
                Artwork art = artworkMapper.selectById(artworkId);
                if (art == null || art.getDeletedAt() != null
                        || !principal.userId().equals(art.getAuthorUserId())
                        || !"PUBLIC".equalsIgnoreCase(art.getVisibility())
                        || !"PUBLISHED".equalsIgnoreCase(art.getPublishStatus())
                        || !"APPROVED".equalsIgnoreCase(art.getModerationStatus())) {
                    throw new BusinessException(ErrorCode.FORBIDDEN,
                            "Pinned artworks must be your own published public artworks");
                }
            }
        }
        if (req.bannerMediaId() != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(principal.userId(), req.bannerMediaId());
        }
        if (req.featuredFursonaId() != null) {
            Fursona featured = fursonaMapper.selectById(req.featuredFursonaId());
            if (featured == null || featured.getDeletedAt() != null
                    || !featured.getOwnerUserId().equals(principal.userId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Featured fursona must belong to you");
            }
        }
        List<String> rawBadges = req.pinnedBadgeCodes() == null ? List.of() : req.pinnedBadgeCodes();
        if (rawBadges.size() > 10) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Maximum 10 pinned badges allowed");
        }
        List<String> cleanBadges = rawBadges.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
        if (cleanBadges.size() != rawBadges.size()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "pinnedBadgeCodes must contain unique non-blank codes");
        }
        if (!cleanBadges.isEmpty() && (userBadgeMapper != null || creatorVerificationService != null)) {
            Set<String> ownedCodes = new HashSet<>();
            if (userBadgeMapper != null && communityBadgeMapper != null) {
                List<Long> badgeIds = userBadgeMapper.selectList(new LambdaQueryWrapper<UserBadge>()
                                .eq(UserBadge::getUserId, principal.userId()))
                        .stream()
                        .map(UserBadge::getBadgeId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();
                if (!badgeIds.isEmpty()) {
                    for (CommunityBadge b : communityBadgeMapper.selectList(new LambdaQueryWrapper<CommunityBadge>()
                            .in(CommunityBadge::getId, badgeIds))) {
                        if (b != null && !Boolean.FALSE.equals(b.getEnabled())
                                && b.getCode() != null && !b.getCode().isBlank()) {
                            ownedCodes.add(b.getCode().trim().toUpperCase(Locale.ROOT));
                        }
                    }
                }
            }
            if (creatorVerificationService != null) {
                for (CreatorVerification v : creatorVerificationService.listApprovedBadges(principal.userId())) {
                    if (v != null && v.getCreatorType() != null && !v.getCreatorType().isBlank()) {
                        String upperType = v.getCreatorType().trim().toUpperCase(Locale.ROOT);
                        ownedCodes.add(upperType);
                        ownedCodes.add("CREATOR_" + upperType);
                    }
                }
            }
            for (String code : cleanBadges) {
                if (!ownedCodes.contains(code.toUpperCase(Locale.ROOT))) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Pinned badge is not owned by you: " + code);
                }
            }
        }
        UserProfileShowcase existing = showcaseMapper.selectById(principal.userId());
        UserProfileShowcase row = existing == null ? new UserProfileShowcase() : existing;
        row.setUserId(principal.userId());
        row.setFeaturedFursonaId(req.featuredFursonaId());
        row.setPinnedArtworkIds(pinned);
        row.setPinnedBadgeCodes(cleanBadges);
        row.setBannerMediaId(req.bannerMediaId());
        row.setThemeAccentHex(accent.toUpperCase());
        row.setUpdatedAt(OffsetDateTime.now());
        if (existing == null) showcaseMapper.insert(row); else showcaseMapper.updateById(row);
        if (userMapper != null) {
            User u = userMapper.selectById(principal.userId());
            if (u != null) {
                boolean changed = false;
                if (req.featuredFursonaId() != null && !Objects.equals(u.getPrimaryFursonaId(), req.featuredFursonaId())) {
                    u.setPrimaryFursonaId(req.featuredFursonaId());
                    changed = true;
                }
                if (req.bannerMediaId() != null && !Objects.equals(u.getBannerMediaId(), req.bannerMediaId())) {
                    u.setBannerMediaId(req.bannerMediaId());
                    changed = true;
                }
                if (changed) {
                    u.setUpdatedAt(OffsetDateTime.now());
                    userMapper.updateById(u);
                }
            }
        }
        return ApiResponse.ok(row);
    }

    @GetMapping("/users/{userId}")
    public ApiResponse<UserProfileShowcase> getShowcase(@PathVariable Long userId,
                                                        @AuthenticationPrincipal AuthPrincipal principal) {
        Long viewerId = principal == null ? null : principal.userId();
        String viewerRole = principal == null ? null : principal.role();
        if (userMapper != null) {
            User target = userMapper.selectById(userId);
            if (target == null || target.getDeletedAt() != null
                    || "DELETED".equals(target.getStatus()) || "PENDING_DELETION".equals(target.getStatus())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
            }
            String visibility = "PUBLIC";
            if (privacyMapper != null) {
                UserPrivacySetting privacy = privacyMapper.selectById(userId);
                if (privacy != null && privacy.getProfileVisibility() != null) {
                    visibility = privacy.getProfileVisibility();
                }
            }
            if (abacPolicyEngine != null) {
                abacPolicyEngine.assertCanView(viewerId, viewerRole, userId, visibility, "APPROVED");
            }
        }
        UserProfileShowcase row = showcaseMapper.selectById(userId);
        if (row == null) return ApiResponse.ok(null);
        if (abacPolicyEngine != null) {
            if (row.getFeaturedFursonaId() != null) {
                Fursona featured = fursonaMapper.selectById(row.getFeaturedFursonaId());
                if (featured == null || featured.getDeletedAt() != null
                        || !abacPolicyEngine.canView(viewerId, viewerRole, featured.getOwnerUserId(),
                        featured.getVisibility(), "APPROVED")) {
                    row.setFeaturedFursonaId(null);
                }
            }
            if (row.getPinnedArtworkIds() != null && artworkMapper != null) {
                List<Long> visiblePins = row.getPinnedArtworkIds().stream()
                        .filter(Objects::nonNull)
                        .filter(artworkId -> {
                            Artwork art = artworkMapper.selectById(artworkId);
                            return art != null && art.getDeletedAt() == null
                                    && abacPolicyEngine.canViewArtwork(viewerId, viewerRole, art.getAuthorUserId(),
                                    art.getVisibility(), art.getModerationStatus(), art.getPublishStatus());
                        })
                        .distinct()
                        .limit(6)
                        .toList();
                row.setPinnedArtworkIds(visiblePins);
            }
        }
        return ApiResponse.ok(row);
    }

    public record FormRequest(@NotBlank @Size(max = 100) String formName,
                              @Size(max = 1000) String description,
                              Long refMediaId,
                              int sortOrder) {}
    public record ShowcaseRequest(Long featuredFursonaId,
                                  @Size(max = 6) List<Long> pinnedArtworkIds,
                                  @Size(max = 10) List<@Size(max = 48) String> pinnedBadgeCodes,
                                  Long bannerMediaId,
                                  @Size(max = 7) String themeAccentHex) {}
}
