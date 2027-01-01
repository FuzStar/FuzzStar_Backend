package com.fuzstar.backend.identity.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.AuthStateCache;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.identity.IdentityController;
import com.fuzstar.backend.identity.mapper.InviteCodeMapper;
import com.fuzstar.backend.identity.mapper.UserBlockMapper;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.InviteCode;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserNotificationPreference;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class IdentityService {

    private final UserMapper userMapper;
    private final UserPrivacySettingMapper privacyMapper;
    private final UserBlockMapper blockMapper;
    private final InviteCodeMapper inviteCodeMapper;
    private final DynamicConfigService configService;
    private final AbacPolicyEngine abac;
    private final JsonMapper jsonMapper;
    private final FursonaMapper fursonaMapper;
    private final SensitiveWordSafetyAdapter safety;
    private final AuthStateCache authStateCache;
    @Autowired(required = false)
    private NotificationPreferenceService notificationPreferenceService;
    @Autowired
    private MediaOwnershipGuard mediaOwnershipGuard;

    public IdentityService(UserMapper userMapper,
                           UserPrivacySettingMapper privacyMapper,
                           UserBlockMapper blockMapper,
                           InviteCodeMapper inviteCodeMapper,
                           DynamicConfigService configService,
                           AbacPolicyEngine abac,
                           JsonMapper jsonMapper) {
        this(userMapper, privacyMapper, blockMapper, inviteCodeMapper, configService, abac, jsonMapper, null, null, null);
    }

    @Autowired
    public IdentityService(UserMapper userMapper,
                           UserPrivacySettingMapper privacyMapper,
                           UserBlockMapper blockMapper,
                           InviteCodeMapper inviteCodeMapper,
                           DynamicConfigService configService,
                           AbacPolicyEngine abac,
                           JsonMapper jsonMapper,
                           FursonaMapper fursonaMapper,
                           SensitiveWordSafetyAdapter safety,
                           AuthStateCache authStateCache) {
        this.userMapper = userMapper;
        this.privacyMapper = privacyMapper;
        this.blockMapper = blockMapper;
        this.inviteCodeMapper = inviteCodeMapper;
        this.configService = configService;
        this.abac = abac;
        this.jsonMapper = jsonMapper;
        this.fursonaMapper = fursonaMapper;
        this.safety = safety;
        this.authStateCache = authStateCache;
    }

    public Map<String, Object> me(Long userId) {
        User u = userMapper.selectById(userId);
        if (u == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", u.getId());
        data.put("username", u.getUsername());
        data.put("nickname", u.getNickname());
        data.put("email", u.getEmail());
        data.put("avatarMediaId", u.getAvatarMediaId());
        data.put("bannerMediaId", u.getBannerMediaId());
        data.put("bio", u.getBio());
        data.put("pronouns", u.getPronouns() == null ? "" : u.getPronouns());
        data.put("region", u.getRegion() == null ? "" : u.getRegion());
        data.put("creatorRoles", u.getCreatorRoles() == null ? List.of() : u.getCreatorRoles());
        data.put("creatorStatusBadge", u.getCreatorStatusBadge() == null ? "NONE" : u.getCreatorStatusBadge());
        data.put("creatorDirectoryListed", Boolean.TRUE.equals(u.getCreatorDirectoryListed()));
        data.put("interestTags", u.getInterestTags() == null ? List.of() : u.getInterestTags());
        data.put("primaryFursonaId", u.getPrimaryFursonaId());
        data.put("birthday", u.getBirthday());
        data.put("showBirthday", Boolean.TRUE.equals(u.getShowBirthday()));
        data.put("externalLinks", u.getExternalLinks() == null ? "[]" : u.getExternalLinks());
        data.put("role", u.getRole());
        data.put("status", u.getStatus());
        data.put("lastLoginAt", u.getLastLoginAt());
        data.put("createdAt", u.getCreatedAt());
        return data;
    }

    public Map<String, Object> publicProfile(String username, Long viewerId, String viewerRole) {
        User target = userMapper.findByUsernameActive(username);
        if (target == null || "DELETED".equals(target.getStatus()) || "PENDING_DELETION".equals(target.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        UserPrivacySetting privacy = privacyMapper.selectById(target.getId());
        String visibility = privacy == null ? "PUBLIC" : privacy.getProfileVisibility();
        abac.assertCanView(viewerId, viewerRole, target.getId(), visibility, "APPROVED");

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", target.getId());
        data.put("username", target.getUsername());
        data.put("nickname", target.getNickname());
        data.put("avatarMediaId", target.getAvatarMediaId());
        data.put("bannerMediaId", target.getBannerMediaId());
        data.put("bio", target.getBio());
        data.put("pronouns", target.getPronouns() == null ? "" : target.getPronouns());
        data.put("region", target.getRegion() == null ? "" : target.getRegion());
        data.put("creatorRoles", target.getCreatorRoles() == null ? List.of() : target.getCreatorRoles());
        data.put("creatorStatusBadge", target.getCreatorStatusBadge() == null ? "NONE" : target.getCreatorStatusBadge());
        data.put("interestTags", target.getInterestTags() == null ? List.of() : target.getInterestTags());
        data.put("primaryFursonaId", target.getPrimaryFursonaId());
        boolean memorialized = "MEMORIALIZED".equals(target.getStatus());
        data.put("memorialized", memorialized);
        if (memorialized) {
            data.put("noindex", configService.getBoolean("memorial.noindex_enabled"));
        } else if (Boolean.TRUE.equals(target.getShowBirthday()) && target.getBirthday() != null) {
            data.put("birthday", target.getBirthday());
        }
        data.put("externalLinks", target.getExternalLinks() == null ? "[]" : target.getExternalLinks());
        data.put("createdAt", target.getCreatedAt());
        return data;
    }

    public void updateProfile(Long userId, IdentityController.UpdateProfileRequest req) {
        User u = userMapper.selectById(userId);
        if (req.nickname() != null && !req.nickname().isBlank()) {
            u.setNickname(sanitize(req.nickname().trim()));
        }
        if (req.bio() != null) {
            u.setBio(sanitize(req.bio()));
        }
        if (req.avatarMediaId() != null) {
            if (mediaOwnershipGuard != null) mediaOwnershipGuard.assertOwned(userId, req.avatarMediaId());
            u.setAvatarMediaId(req.avatarMediaId());
        }
        if (req.bannerMediaId() != null) {
            if (mediaOwnershipGuard != null) mediaOwnershipGuard.assertOwned(userId, req.bannerMediaId());
            u.setBannerMediaId(req.bannerMediaId());
        }
        if (req.pronouns() != null) {
            u.setPronouns(sanitize(req.pronouns().trim()));
        }
        if (req.region() != null) {
            u.setRegion(sanitize(req.region().trim()));
        }
        if (req.creatorRoles() != null) {
            List<String> allowed = configService.getCsvList("identity.allowed_creator_roles").stream()
                    .map(r -> r.toUpperCase(Locale.ROOT)).toList();
            List<String> normalized = req.creatorRoles().stream()
                    .filter(Objects::nonNull)
                    .map(r -> r.trim().toUpperCase(Locale.ROOT))
                    .distinct()
                    .toList();
            for (String role : normalized) {
                if (!allowed.contains(role)) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Disallowed creator role: " + role);
                }
            }
            u.setCreatorRoles(normalized);
        }
        if (req.creatorStatusBadge() != null) {
            String badge = req.creatorStatusBadge().trim().toUpperCase(Locale.ROOT);
            List<String> allowedBadges = configService.getCsvList("identity.allowed_creator_status_badges").stream()
                    .map(b -> b.toUpperCase(Locale.ROOT)).toList();
            if (!allowedBadges.contains(badge)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Disallowed creator status badge: " + badge);
            }
            u.setCreatorStatusBadge(badge);
        }
        if (req.creatorDirectoryListed() != null) {
            u.setCreatorDirectoryListed(req.creatorDirectoryListed());
        }
        if (req.interestTags() != null) {
            int maxTags = configService.getInt("identity.max_interest_tags");
            List<String> cleaned = req.interestTags().stream()
                    .filter(Objects::nonNull)
                    .map(t -> sanitize(t.trim()))
                    .filter(t -> !t.isEmpty())
                    .distinct()
                    .toList();
            if (cleaned.size() > maxTags) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "Too many interest tags; max allowed is " + maxTags);
            }
            u.setInterestTags(cleaned);
        }
        if (req.primaryFursonaId() != null) {
            if (fursonaMapper != null) {
                Fursona f = fursonaMapper.selectById(req.primaryFursonaId());
                if (f == null || f.getDeletedAt() != null || !f.getOwnerUserId().equals(userId)) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Primary fursona must belong to current user");
                }
            }
            u.setPrimaryFursonaId(req.primaryFursonaId());
        }
        if (req.birthday() != null) {
            u.setBirthday(req.birthday());
        }
        if (req.showBirthday() != null) {
            u.setShowBirthday(req.showBirthday());
        }
        if (req.externalLinks() != null) {
            validateExternalLinks(req.externalLinks());
            try {
                u.setExternalLinks(jsonMapper.writeValueAsString(req.externalLinks()));
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid external links format");
            }
        }
        u.setUpdatedAt(OffsetDateTime.now());
        userMapper.updateById(u);
        if (authStateCache != null) authStateCache.evictUser(userId);
    }

    public void validateExternalLinks(List<IdentityController.ExternalLink> links) {
        List<String> allowedDomains = configService.getCsvList("moderation.external_link_allowed_domains").stream()
                .map(d -> d.toLowerCase(Locale.ROOT))
                .toList();
        for (IdentityController.ExternalLink link : links) {
            URI uri;
            try {
                uri = URI.create(link.url().trim());
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Malformed URL: " + link.url());
            }
            String scheme = uri.getScheme();
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Only HTTP(S) external links are allowed");
            }
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            boolean allowed = allowedDomains.stream().anyMatch(d -> host.equals(d) || host.endsWith("." + d));
            if (!allowed) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "External domain is not in non-commercial whitelist: " + host);
            }
        }
    }

    public UserNotificationPreference getNotificationPreferences(Long userId) {
        if (notificationPreferenceService == null) {
            return UserNotificationPreference.defaults(userId);
        }
        return notificationPreferenceService.getOrDefault(userId);
    }

    public UserNotificationPreference updateNotificationPreferences(Long userId, UserNotificationPreference body) {
        if (body == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Request body required");
        }
        if (notificationPreferenceService == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Notification preference service unavailable");
        }
        return notificationPreferenceService.update(userId, body);
    }

    public UserPrivacySetting getPrivacy(Long userId) {
        return privacyMapper.selectById(userId);
    }

    public UserPrivacySetting updatePrivacy(Long userId, UserPrivacySetting body) {
        if (body == null) throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Request body required");
        if (body.getProfileVisibility() != null
                && !List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(body.getProfileVisibility())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid profile visibility");
        }
        if (body.getCommentPermission() != null
                && !List.of("EVERYONE", "FOLLOWERS_ONLY", "NOBODY").contains(body.getCommentPermission())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid comment permission");
        }
        if (body.getFursonaTagApproval() != null
                && !List.of("REQUIRE_APPROVAL", "AUTO_APPROVE").contains(body.getFursonaTagApproval())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid fursona tag approval mode");
        }
        OffsetDateTime now = OffsetDateTime.now();
        UserPrivacySetting existing = privacyMapper.selectById(userId);
        if (existing == null) {
            body.setUserId(userId);
            body.setUpdatedAt(now);
            privacyMapper.insert(body);
        } else {
            if (body.getProfileVisibility() != null) existing.setProfileVisibility(body.getProfileVisibility());
            if (body.getCommentPermission() != null) existing.setCommentPermission(body.getCommentPermission());
            if (body.getFursonaTagApproval() != null) existing.setFursonaTagApproval(body.getFursonaTagApproval());
            if (body.getDefaultWatermarkOn() != null) existing.setDefaultWatermarkOn(body.getDefaultWatermarkOn());
            existing.setUpdatedAt(now);
            privacyMapper.updateById(existing);
        }
        if (authStateCache != null) authStateCache.evictUser(userId);
        return privacyMapper.selectById(userId);
    }

    public void block(Long actorId, Long targetUserId) {
        if (actorId.equals(targetUserId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Cannot block yourself");
        }
        blockMapper.insertBlock(actorId, targetUserId);
    }

    public void unblock(Long actorId, Long targetUserId) {
        blockMapper.deleteBlock(actorId, targetUserId);
    }

    public List<Long> listBlocks(Long userId) {
        return blockMapper.findBlockedIds(userId);
    }

    public InviteCode createInviteCode(Long issuerId, int maxUses, OffsetDateTime expiresAt) {
        InviteCode code = new InviteCode();
        code.setCode(HashUtils.randomToken(6).toUpperCase());
        code.setIssuerUserId(issuerId);
        code.setMaxUses(maxUses);
        code.setUsedCount(0);
        code.setExpiresAt(expiresAt);
        code.setEnabled(true);
        code.setCreatedAt(OffsetDateTime.now());
        inviteCodeMapper.insert(code);
        return code;
    }

    private String sanitize(String input) {
        return safety == null ? input : safety.sanitizePlainText(input);
    }
}
