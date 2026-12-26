package com.fuzstar.backend.card;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.fursona.mapper.FursonaImageMapper;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.FursonaImage;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Share Cards (Aggregated Payload for React Rendering)")
public class ShareCardController {

    private final UserMapper userMapper;
    private final UserPrivacySettingMapper privacyMapper;
    private final FursonaMapper fursonaMapper;
    private final FursonaImageMapper fursonaImageMapper;
    private final ArtworkMapper artworkMapper;
    private final AbacPolicyEngine abac;

    public ShareCardController(UserMapper userMapper,
                               UserPrivacySettingMapper privacyMapper,
                               FursonaMapper fursonaMapper,
                               FursonaImageMapper fursonaImageMapper,
                               ArtworkMapper artworkMapper,
                               AbacPolicyEngine abac) {
        this.userMapper = userMapper;
        this.privacyMapper = privacyMapper;
        this.fursonaMapper = fursonaMapper;
        this.fursonaImageMapper = fursonaImageMapper;
        this.artworkMapper = artworkMapper;
        this.abac = abac;
    }

    @GetMapping("/api/v1/users/{username}/card")
    @Operation(summary = "Aggregated social introduction card (扩列名片) payload")
    public ApiResponse<Map<String, Object>> userCard(@PathVariable String username,
                                                     @AuthenticationPrincipal AuthPrincipal principal) {
        User u = userMapper.findByUsernameActive(username);
        if (u == null || "DELETED".equals(u.getStatus()) || "PENDING_DELETION".equals(u.getStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        UserPrivacySetting privacy = privacyMapper.selectById(u.getId());
        String visibility = privacy == null ? "PUBLIC" : privacy.getProfileVisibility();
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanView(viewerId, role, u.getId(), visibility, "APPROVED");

        Fursona primary = u.getPrimaryFursonaId() == null ? null : fursonaMapper.selectById(u.getPrimaryFursonaId());
        if (primary != null && (primary.getDeletedAt() != null
                || !abac.canView(viewerId, role, primary.getOwnerUserId(), primary.getVisibility(), "APPROVED"))) {
            primary = null;
        }
        List<Artwork> samples = artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getAuthorUserId, u.getId())
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getPublishedAt)
                .last("LIMIT 4"));

        Map<String, Object> card = new LinkedHashMap<>();
        card.put("username", u.getUsername());
        card.put("nickname", u.getNickname());
        card.put("avatarMediaId", u.getAvatarMediaId());
        card.put("bannerMediaId", u.getBannerMediaId());
        card.put("pronouns", u.getPronouns() == null ? "" : u.getPronouns());
        card.put("region", u.getRegion() == null ? "" : u.getRegion());
        card.put("creatorRoles", u.getCreatorRoles() == null ? List.of() : u.getCreatorRoles());
        card.put("interestTags", u.getInterestTags() == null ? List.of() : u.getInterestTags());
        card.put("externalLinks", u.getExternalLinks() == null ? "[]" : u.getExternalLinks());
        card.put("primaryFursona", primary == null ? null : publicFursona(primary));
        card.put("sampleArtworks", samples.stream().map(ShareCardController::publicArtwork).toList());
        return ApiResponse.ok(card);
    }

    @GetMapping("/api/v1/fursonas/{id}/card")
    @Operation(summary = "Aggregated fursona reference share card payload")
    public ApiResponse<Map<String, Object>> fursonaCard(@PathVariable Long id,
                                                        @AuthenticationPrincipal AuthPrincipal principal) {
        Fursona f = fursonaMapper.selectById(id);
        if (f == null || f.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanView(viewerId, role, f.getOwnerUserId(), f.getVisibility(), "APPROVED");

        List<FursonaImage> refs = fursonaImageMapper.selectList(new LambdaQueryWrapper<FursonaImage>()
                .eq(FursonaImage::getFursonaId, id)
                .orderByAsc(FursonaImage::getSortOrder)
                .last("LIMIT 4"));

        return ApiResponse.ok(Map.of(
                "id", f.getId(),
                "name", f.getName(),
                "species", f.getSpecies(),
                "tagline", f.getTagline(),
                "colorPalette", f.getColorPalette() == null ? "[]" : f.getColorPalette(),
                "tags", f.getTags() == null ? List.of() : f.getTags(),
                "currentVersion", f.getCurrentVersion(),
                "referenceImages", refs
        ));
    }

    /** Public share-card projection: never serialize moderation/publish internals or soft-delete fields. */
    private static Map<String, Object> publicFursona(Fursona f) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", f.getId());
        out.put("ownerUserId", f.getOwnerUserId());
        out.put("name", f.getName());
        out.put("species", f.getSpecies());
        out.put("subSpecies", f.getSubSpecies());
        out.put("genderLabel", f.getGenderLabel());
        out.put("tagline", f.getTagline());
        out.put("loreMarkdown", f.getLoreMarkdown());
        out.put("colorPalette", f.getColorPalette());
        out.put("tags", f.getTags() == null ? List.of() : f.getTags());
        out.put("visibility", f.getVisibility());
        out.put("watermarkPolicy", f.getWatermarkPolicy());
        out.put("designerCredit", f.getDesignerCredit());
        out.put("currentVersion", f.getCurrentVersion());
        out.put("createdAt", f.getCreatedAt());
        return out;
    }

    private static Map<String, Object> publicArtwork(Artwork a) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", a.getId());
        out.put("authorUserId", a.getAuthorUserId());
        out.put("kind", a.getKind());
        out.put("title", a.getTitle());
        out.put("description", a.getDescription());
        out.put("creatorCredits", a.getCreatorCredits());
        out.put("isHumanCreatedDeclared", a.getIsHumanCreatedDeclared());
        out.put("conventionId", a.getConventionId());
        out.put("tags", a.getTags() == null ? List.of() : a.getTags());
        out.put("visibility", a.getVisibility());
        out.put("likeCount", a.getLikeCount());
        out.put("bookmarkCount", a.getBookmarkCount());
        out.put("commentCount", a.getCommentCount());
        out.put("licenseCode", a.getLicenseCode());
        out.put("noAiTraining", a.getNoAiTraining());
        out.put("commentsDisabled", a.getCommentsDisabled());
        out.put("publishedAt", a.getPublishedAt());
        out.put("createdAt", a.getCreatedAt());
        return out;
    }
}
