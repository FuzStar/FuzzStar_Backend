package com.fuzstar.backend.gallery.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.audit.service.AuditService;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.cache.PublicContentCache;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkFursonaTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkFursonaTag;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/artworks")
@Tag(name = "Gallery & @Fursona Claims")
public class ArtworkController {

    private final ArtworkMapper artworkMapper;
    private final ArtworkFursonaTagMapper tagMapper;
    private final FursonaMapper fursonaMapper;
    private final UserPrivacySettingMapper privacyMapper;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;
    private final DynamicConfigService configService;
    private final PublicContentCache publicCache;
    private final ObjectMapper objectMapper;
    private final AuditService auditService;
    private static final Set<String> KINDS = Set.of("ARTWORK", "FURSUIT_PHOTO", "CON_PHOTO", "REFERENCE_UPDATE");
    private static final Set<String> VISIBILITIES = Set.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE");
    private static final int MAX_FURSONA_TAGS = 20;

    public ArtworkController(ArtworkMapper artworkMapper,
                             ArtworkFursonaTagMapper tagMapper,
                             FursonaMapper fursonaMapper,
                             UserPrivacySettingMapper privacyMapper,
                             AbacPolicyEngine abac,
                             SensitiveWordSafetyAdapter safety,
                             DynamicConfigService configService,
                             PublicContentCache publicCache,
                             ObjectMapper objectMapper,
                             AuditService auditService) {
        this.artworkMapper = artworkMapper;
        this.tagMapper = tagMapper;
        this.fursonaMapper = fursonaMapper;
        this.privacyMapper = privacyMapper;
        this.abac = abac;
        this.safety = safety;
        this.configService = configService;
        this.publicCache = publicCache;
        this.objectMapper = objectMapper;
        this.auditService = auditService;
    }

    @PostMapping
    @RequireFeature(configKey = "feature.gallery.enabled", penaltyFeature = "CREATE_ARTWORK", blockWhenMuted = true)
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Publish artwork/fursuit photo/con photo (enforces human-created declaration & creator credits)")
    public ApiResponse<Artwork> create(@Valid @RequestBody CreateArtworkRequest req,
                                       @AuthenticationPrincipal AuthPrincipal principal) {
        if (configService.getBoolean("moderation.require_human_created_declaration")
                && !Boolean.TRUE.equals(req.humanCreatedDeclared())) {
            throw new BusinessException(ErrorCode.HUMAN_DECLARATION_REQUIRED);
        }
        String cleanTitle = safety.sanitizePlainText(req.title());
        String cleanDesc = safety.sanitizeMarkdownText(req.description());
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(cleanTitle + " " + cleanDesc);
        if (check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
        String kind = req.kind() == null ? "ARTWORK" : req.kind();
        if (!KINDS.contains(kind)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid artwork kind");
        }
        String visibility = req.visibility() == null ? "PUBLIC" : req.visibility();
        if (!VISIBILITIES.contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid artwork visibility");
        }
        List<Long> taggedIds = req.taggedFursonaIds() == null ? List.of() : req.taggedFursonaIds().stream()
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (taggedIds.size() > MAX_FURSONA_TAGS) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many tagged fursonas");
        }
        if (req.creatorCreditsJson() != null && !req.creatorCreditsJson().isBlank()) {
            try {
                var creditsNode = objectMapper.readTree(req.creatorCreditsJson());
                if (creditsNode == null || !creditsNode.isArray()) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "creatorCreditsJson must be a JSON array");
                }
            } catch (BusinessException e) { throw e; }
            catch (Exception e) { throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid creatorCreditsJson"); }
        }
        String modMode = configService.getString("moderation.mode");
        String status = (check.decision() == ContentSafetyGateway.Decision.REVIEW || "REVIEW_THEN_POST".equals(modMode))
                ? "PENDING" : "APPROVED";

        Artwork a = new Artwork();
        a.setAuthorUserId(principal.userId());
        a.setKind(kind);
        a.setTitle(cleanTitle);
        a.setDescription(cleanDesc);
        a.setCreatorCredits(req.creatorCreditsJson() == null ? "[]" : req.creatorCreditsJson());
        a.setIsHumanCreatedDeclared(Boolean.TRUE.equals(req.humanCreatedDeclared()));
        a.setConventionId(req.conventionId());
        a.setTags(req.tags() == null ? List.of() : req.tags());
        a.setVisibility(visibility);
        a.setModerationStatus(status);
        a.setLikeCount(0);
        a.setBookmarkCount(0);
        a.setCommentCount(0);
        OffsetDateTime now = OffsetDateTime.now();
        a.setPublishedAt(now);
        a.setCreatedAt(now);
        a.setUpdatedAt(now);
        artworkMapper.insert(a);
        publicCache.evictByPrefix("artworks:feed:");

        if (!taggedIds.isEmpty()) {
            for (Long fursonaId : taggedIds) {
                Fursona target = fursonaMapper.selectById(fursonaId);
                if (target == null || target.getDeletedAt() != null) {
                    continue;
                }
                abac.assertNotBlocked(principal.userId(), target.getOwnerUserId());
                String claimStatus = resolveClaimStatus(principal.userId(), target.getOwnerUserId());
                ArtworkFursonaTag tag = new ArtworkFursonaTag();
                tag.setArtworkId(a.getId());
                tag.setFursonaId(fursonaId);
                tag.setTaggedByUserId(principal.userId());
                tag.setClaimStatus(claimStatus);
                tag.setCreatedAt(now);
                if ("APPROVED".equals(claimStatus)) {
                    tag.setReviewedAt(now);
                }
                tagMapper.insert(tag);
            }
        }
        return ApiResponse.ok(a);
    }

    @GetMapping
    @RequireFeature(configKey = "feature.gallery.enabled")
    @Operation(summary = "List public artworks chronologically or by convention (no personalized algorithm)")
    public ApiResponse<List<Artwork>> feed(@RequestParam(required = false) Long conventionId,
                                           @RequestParam(required = false) String kind) {
        String key = "artworks:feed:" + (conventionId == null ? "" : conventionId) + ":" + (kind == null ? "" : kind.trim());
        return ApiResponse.ok(publicCache.get(key, () -> artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .isNull(Artwork::getDeletedAt)
                .eq(conventionId != null, Artwork::getConventionId, conventionId)
                .eq(kind != null && !kind.isBlank(), Artwork::getKind, kind)
                .orderByDesc(Artwork::getPublishedAt)
                .last("LIMIT 50"))));
    }

    @PostMapping("/claims/{claimId}/review")
    @Operation(summary = "Fursona owner approves or rejects an @fursona tag claim")
    public ApiResponse<ArtworkFursonaTag> reviewClaim(@PathVariable Long claimId,
                                                      @Valid @RequestBody ReviewClaimRequest req,
                                                      @AuthenticationPrincipal AuthPrincipal principal) {
        ArtworkFursonaTag tag = tagMapper.selectById(claimId);
        if (tag == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Claim not found");
        }
        Fursona f = fursonaMapper.selectById(tag.getFursonaId());
        if (f == null || !f.getOwnerUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only fursona owner can review this claim");
        }
        tag.setClaimStatus(req.approve() ? "APPROVED" : "REJECTED");
        tag.setReviewedAt(OffsetDateTime.now());
        tagMapper.updateById(tag);
        return ApiResponse.ok(tag);
    }

    private String resolveClaimStatus(Long authorId, Long ownerId) {
        if (authorId.equals(ownerId)) {
            return "APPROVED";
        }
        UserPrivacySetting setting = privacyMapper.selectById(ownerId);
        if (setting != null && "AUTO_APPROVE".equals(setting.getFursonaTagApproval())) {
            return "APPROVED";
        }
        return "PENDING";
    }

    public record CreateArtworkRequest(
            String kind,
            @NotBlank String title,
            String description,
            String creatorCreditsJson,
            @NotNull Boolean humanCreatedDeclared,
            Long conventionId,
            List<String> tags,
            String visibility,
            List<Long> taggedFursonaIds
    ) {}

    public record ReviewClaimRequest(@NotNull Boolean approve) {}
}
