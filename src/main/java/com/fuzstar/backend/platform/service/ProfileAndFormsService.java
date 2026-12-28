package com.fuzstar.backend.platform.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Service
public class ProfileAndFormsService {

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

    public ProfileAndFormsService(FursonaAltFormMapper formMapper,
                                  UserProfileShowcaseMapper showcaseMapper,
                                  FursonaMapper fursonaMapper) {
        this.formMapper = formMapper;
        this.showcaseMapper = showcaseMapper;
        this.fursonaMapper = fursonaMapper;
    }

    public void setArtworkMapper(ArtworkMapper artworkMapper) {
        this.artworkMapper = artworkMapper;
    }

    public FursonaAltForm addForm(Long ownerId, Long fursonaId, String formName,
                                   String description, Long refMediaId, int sortOrder) {
        Fursona fursona = fursonaMapper.selectById(fursonaId);
        if (fursona == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        if (!fursona.getOwnerUserId().equals(ownerId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the fursona owner can add alternate forms");
        }
        FursonaAltForm form = new FursonaAltForm();
        form.setFursonaId(fursonaId);
        form.setFormName(formName.trim());
        form.setDescription(description == null ? "" : description.trim());
        if (refMediaId != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(ownerId, refMediaId);
        }
        form.setRefMediaId(refMediaId);
        form.setSortOrder(sortOrder);
        form.setCreatedAt(OffsetDateTime.now());
        formMapper.insert(form);
        return form;
    }

    public List<FursonaAltForm> listForms(Long viewerId, String viewerRole, Long fursonaId) {
        Fursona fursona = fursonaMapper.selectById(fursonaId);
        if (fursona == null || fursona.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        if (abacPolicyEngine != null) {
            abacPolicyEngine.assertCanView(viewerId, viewerRole,
                    fursona.getOwnerUserId(), fursona.getVisibility(), "APPROVED");
        }
        return formMapper.selectList(new LambdaQueryWrapper<FursonaAltForm>()
                .eq(FursonaAltForm::getFursonaId, fursonaId)
                .orderByAsc(FursonaAltForm::getSortOrder));
    }

    public UserProfileShowcase updateMyShowcase(Long userId, Long featuredFursonaId,
                                                  List<Long> pinnedArtworkIds, List<String> pinnedBadgeCodes,
                                                  Long bannerMediaId, String themeAccentHex) {
        String accent = themeAccentHex == null || themeAccentHex.isBlank() ? "#5B8DEF" : themeAccentHex.trim();
        if (!accent.matches("^#[0-9A-Fa-f]{6}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "themeAccentHex must be a #RRGGBB color");
        }
        List<Long> pinned = pinnedArtworkIds == null ? List.of() : pinnedArtworkIds;
        if (pinned.size() > 6) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Maximum 6 pinned artworks allowed");
        }
        List<Long> distinctPinned = pinned.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (distinctPinned.size() != pinned.size() || distinctPinned.stream().anyMatch(id -> id <= 0)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "pinnedArtworkIds must contain unique positive IDs");
        }
        if (artworkMapper != null) {
            for (Long artworkId : distinctPinned) {
                Artwork art = artworkMapper.selectById(artworkId);
                if (art == null || art.getDeletedAt() != null
                        || !userId.equals(art.getAuthorUserId())
                        || !"PUBLIC".equalsIgnoreCase(art.getVisibility())
                        || !"PUBLISHED".equalsIgnoreCase(art.getPublishStatus())
                        || !"APPROVED".equalsIgnoreCase(art.getModerationStatus())) {
                    throw new BusinessException(ErrorCode.FORBIDDEN,
                            "Pinned artworks must be your own published public artworks");
                }
            }
        }
        if (bannerMediaId != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(userId, bannerMediaId);
        }
        if (featuredFursonaId != null) {
            Fursona featured = fursonaMapper.selectById(featuredFursonaId);
            if (featured == null || featured.getDeletedAt() != null
                    || !featured.getOwnerUserId().equals(userId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Featured fursona must belong to you");
            }
        }
        List<String> rawBadges = pinnedBadgeCodes == null ? List.of() : pinnedBadgeCodes;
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
                                .eq(UserBadge::getUserId, userId))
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
                for (CreatorVerification v : creatorVerificationService.listApprovedBadges(userId)) {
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
        UserProfileShowcase existing = showcaseMapper.selectById(userId);
        UserProfileShowcase row = existing == null ? new UserProfileShowcase() : existing;
        row.setUserId(userId);
        row.setFeaturedFursonaId(featuredFursonaId);
        row.setPinnedArtworkIds(pinned);
        row.setPinnedBadgeCodes(cleanBadges);
        row.setBannerMediaId(bannerMediaId);
        row.setThemeAccentHex(accent.toUpperCase());
        row.setUpdatedAt(OffsetDateTime.now());
        if (existing == null) showcaseMapper.insert(row); else showcaseMapper.updateById(row);
        if (userMapper != null) {
            User u = userMapper.selectById(userId);
            if (u != null) {
                boolean changed = false;
                if (featuredFursonaId != null && !Objects.equals(u.getPrimaryFursonaId(), featuredFursonaId)) {
                    u.setPrimaryFursonaId(featuredFursonaId);
                    changed = true;
                }
                if (bannerMediaId != null && !Objects.equals(u.getBannerMediaId(), bannerMediaId)) {
                    u.setBannerMediaId(bannerMediaId);
                    changed = true;
                }
                if (changed) {
                    u.setUpdatedAt(OffsetDateTime.now());
                    userMapper.updateById(u);
                }
            }
        }
        return row;
    }

    public UserProfileShowcase getShowcase(Long userId, Long viewerId, String viewerRole) {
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
        if (row == null) return null;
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
        return row;
    }
}
