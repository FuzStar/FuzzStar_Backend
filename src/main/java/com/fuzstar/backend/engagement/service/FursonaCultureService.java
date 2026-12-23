package com.fuzstar.backend.engagement.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.engagement.mapper.*;
import com.fuzstar.backend.engagement.model.*;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class FursonaCultureService {

    private static final Set<String> RELATION_TYPES = Set.of(
            "SIBLING", "BEST_FRIEND", "PARTNER", "MENTOR", "SAME_MAKER", "LORE_ALLY");
    private static final Set<String> STATUS_LIGHTS = Set.of("SHOWCASE_ONLY", "CLOSED", "OPEN_INFO");
    private static final Set<String> WIP_STAGES = Set.of("BASE", "FURRING", "SHAVING", "DETAILS", "FINISHED");
    private static final Set<String> PRIVILEGED_ROLES = Set.of("ADMIN", "MODERATOR");

    private final FursonaRelationshipMapper relationshipMapper;
    private final FursonaGiftArtMapper giftArtMapper;
    private final ArtworkSlideMapper slideMapper;
    private final FursuitMakerMapper makerMapper;
    private final FursuitWipStepMapper wipStepMapper;
    private final DynamicConfigService configService;

    @Autowired(required = false)
    private FursonaMapper fursonaMapper;
    @Autowired(required = false)
    private FursuitMapper fursuitMapper;
    @Autowired(required = false)
    private ArtworkMapper artworkMapper;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;
    @Autowired(required = false)
    private AbacPolicyEngine abac;
    @Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;

    public FursonaCultureService(FursonaRelationshipMapper relationshipMapper,
                                 FursonaGiftArtMapper giftArtMapper,
                                 ArtworkSlideMapper slideMapper,
                                 FursuitMakerMapper makerMapper,
                                 FursuitWipStepMapper wipStepMapper,
                                 DynamicConfigService configService) {
        this.relationshipMapper = relationshipMapper;
        this.giftArtMapper = giftArtMapper;
        this.slideMapper = slideMapper;
        this.makerMapper = makerMapper;
        this.wipStepMapper = wipStepMapper;
        this.configService = configService;
    }

    // 1. Bidirectional Fursona Relationships
    @Transactional
    public FursonaRelationship requestRelationship(Long sourceFursonaId, Long targetFursonaId,
                                                   String relationType, String note, Long requesterId) {
        if (!configService.getBoolean("feature.fursona_relationships.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Fursona relationships are disabled");
        }
        if (sourceFursonaId == null || targetFursonaId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "sourceFursonaId and targetFursonaId are required");
        }
        if (sourceFursonaId.equals(targetFursonaId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Cannot relate a fursona to itself");
        }
        String type = cleanText(relationType, 40, "relationType", false).toUpperCase(Locale.ROOT);
        if (!RELATION_TYPES.contains(type)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported relationType");
        }
        if (fursonaMapper != null) {
            Fursona source = fursonaMapper.selectById(sourceFursonaId);
            if (source == null || source.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Source fursona not found");
            }
            if (!Objects.equals(source.getOwnerUserId(), requesterId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "You do not own the source fursona");
            }
            Fursona target = fursonaMapper.selectById(targetFursonaId);
            if (target == null || target.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Target fursona not found");
            }
            if (abac != null) {
                abac.assertCanView(requesterId, "USER", target.getOwnerUserId(), target.getVisibility(), null);
                abac.assertNotBlocked(requesterId, target.getOwnerUserId());
            }
        }
        String cleanNote = cleanText(note, 200, "note", true);
        assertSafe(cleanNote);
        OffsetDateTime now = OffsetDateTime.now();
        FursonaRelationship rel = new FursonaRelationship();
        rel.setSourceFursonaId(sourceFursonaId);
        rel.setTargetFursonaId(targetFursonaId);
        rel.setRelationType(type);
        rel.setNote(cleanNote);
        rel.setStatus("PENDING");
        rel.setRequestedBy(requesterId);
        rel.setCreatedAt(now);
        rel.setUpdatedAt(now);
        relationshipMapper.insert(rel);
        return rel;
    }

    @Transactional
    public FursonaRelationship respondRelationship(Long relId, Long responderId, boolean accept) {
        FursonaRelationship rel = relationshipMapper.selectById(relId);
        if (rel == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Relationship request not found");
        }
        if (!"PENDING".equals(rel.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Relationship request already " + rel.getStatus());
        }
        if (fursonaMapper != null) {
            Fursona target = fursonaMapper.selectById(rel.getTargetFursonaId());
            if (target == null || target.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Target fursona not found");
            }
            if (!Objects.equals(target.getOwnerUserId(), responderId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Only the target fursona owner can respond");
            }
        }
        rel.setStatus(accept ? "ACCEPTED" : "REJECTED");
        rel.setRespondedBy(responderId);
        rel.setUpdatedAt(OffsetDateTime.now());
        relationshipMapper.updateById(rel);
        return rel;
    }

    public List<FursonaRelationship> listAcceptedRelationships(Long fursonaId) {
        return listAcceptedRelationships(fursonaId, null, null);
    }

    public List<FursonaRelationship> listAcceptedRelationships(Long fursonaId, Long viewerId, String viewerRole) {
        assertFursonaVisible(fursonaId, viewerId, viewerRole);
        return relationshipMapper.selectList(new LambdaQueryWrapper<FursonaRelationship>()
                .eq(FursonaRelationship::getStatus, "ACCEPTED")
                .and(w -> w.eq(FursonaRelationship::getSourceFursonaId, fursonaId)
                        .or().eq(FursonaRelationship::getTargetFursonaId, fursonaId))
                .last("LIMIT 200"));
    }

    // 2. Gift Art / Character Gallery
    @Transactional
    public FursonaGiftArt tagGiftArt(Long artworkId, Long fursonaId, Long artistId, String note) {
        if (!configService.getBoolean("feature.gift_art.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Gift art tagging is disabled");
        }
        if (artworkId == null || fursonaId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "artworkId and fursonaId are required");
        }
        if (artworkMapper != null) {
            Artwork artwork = artworkMapper.selectById(artworkId);
            if (artwork == null || artwork.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
            }
            if (!Objects.equals(artwork.getAuthorUserId(), artistId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Only the artwork author can tag it as gift art");
            }
        }
        if (fursonaMapper != null) {
            Fursona fursona = fursonaMapper.selectById(fursonaId);
            if (fursona == null || fursona.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
            }
            if (abac != null) {
                abac.assertCanView(artistId, "USER", fursona.getOwnerUserId(), fursona.getVisibility(), null);
                abac.assertNotBlocked(artistId, fursona.getOwnerUserId());
            }
        }
        String cleanGiftNote = cleanText(note, 200, "note", true);
        assertSafe(cleanGiftNote);
        FursonaGiftArt gift = new FursonaGiftArt();
        gift.setArtworkId(artworkId);
        gift.setFursonaId(fursonaId);
        gift.setArtistId(artistId);
        gift.setNote(cleanGiftNote);
        gift.setStatus("PENDING");
        gift.setCreatedAt(OffsetDateTime.now());
        giftArtMapper.insert(gift);
        return gift;
    }

    @Transactional
    public FursonaGiftArt respondGiftArt(Long giftId, Long reviewerId, boolean approve) {
        FursonaGiftArt gift = giftArtMapper.selectById(giftId);
        if (gift == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Gift art tag not found");
        }
        if (!"PENDING".equals(gift.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Gift art tag is already " + gift.getStatus());
        }
        if (fursonaMapper != null) {
            Fursona fursona = fursonaMapper.selectById(gift.getFursonaId());
            if (fursona == null || fursona.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
            }
            if (!Objects.equals(fursona.getOwnerUserId(), reviewerId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Only the fursona owner can review gift art");
            }
        }
        gift.setStatus(approve ? "APPROVED" : "REJECTED");
        gift.setReviewedBy(reviewerId);
        gift.setReviewedAt(OffsetDateTime.now());
        giftArtMapper.updateById(gift);
        return gift;
    }

    public List<FursonaGiftArt> listApprovedGiftArts(Long fursonaId) {
        return listApprovedGiftArts(fursonaId, null, null);
    }

    public List<FursonaGiftArt> listApprovedGiftArts(Long fursonaId, Long viewerId, String viewerRole) {
        assertFursonaVisible(fursonaId, viewerId, viewerRole);
        return giftArtMapper.selectList(new LambdaQueryWrapper<FursonaGiftArt>()
                .eq(FursonaGiftArt::getFursonaId, fursonaId)
                .eq(FursonaGiftArt::getStatus, "APPROVED")
                .orderByDesc(FursonaGiftArt::getCreatedAt)
                .last("LIMIT 200"));
    }

    // 3. Multi-Image Artwork Slides + Alt-Text
    @Transactional
    public List<ArtworkSlide> replaceSlides(Long artworkId, List<SlideInput> inputs) {
        return replaceSlides(artworkId, inputs, null, null);
    }

    @Transactional
    public List<ArtworkSlide> replaceSlides(Long artworkId, List<SlideInput> inputs, Long operatorId, String operatorRole) {
        if (artworkMapper != null) {
            Artwork artwork = artworkId == null ? null : artworkMapper.selectById(artworkId);
            if (artwork == null || artwork.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
            }
            boolean privileged = operatorRole != null && PRIVILEGED_ROLES.contains(operatorRole.toUpperCase(Locale.ROOT));
            if (!privileged && (operatorId == null || !Objects.equals(operatorId, artwork.getAuthorUserId()))) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Only the artwork author or a moderator can replace slides");
            }
        }
        int maxSlides = Math.min(50, Math.max(1, configService.getInt("engagement.artwork.max_slides")));
        if (inputs == null || inputs.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Slides must not be empty");
        }
        if (inputs.size() > maxSlides) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many slides; max allowed is " + maxSlides);
        }
        List<String> captions = new ArrayList<>();
        List<String> altTexts = new ArrayList<>();
        for (SlideInput in : inputs) {
            if (in == null || in.mediaId() == null) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Each slide requires a mediaId");
            }
            if (mediaOwnershipGuard != null) {
                if (operatorId == null) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Unable to verify media ownership");
                }
                mediaOwnershipGuard.assertOwned(operatorId, in.mediaId());
            }
            String caption = cleanText(in.caption(), 200, "caption", true);
            String altText = cleanText(in.altText(), 500, "altText", true);
            String combined = (caption + " " + altText).trim();
            if (!combined.isEmpty() && safety != null) {
                ContentSafetyGateway.SafetyCheckResult check = safety.checkText(combined);
                if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
                    throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
                }
            }
            captions.add(caption);
            altTexts.add(altText);
        }
        slideMapper.delete(new LambdaQueryWrapper<ArtworkSlide>().eq(ArtworkSlide::getArtworkId, artworkId));
        OffsetDateTime now = OffsetDateTime.now();
        int idx = 0;
        for (int i = 0; i < inputs.size(); i++) {
            ArtworkSlide slide = new ArtworkSlide();
            slide.setArtworkId(artworkId);
            slide.setMediaId(inputs.get(i).mediaId());
            slide.setSortOrder(idx++);
            slide.setCaption(captions.get(i));
            slide.setAltText(altTexts.get(i));
            slide.setCreatedAt(now);
            slideMapper.insert(slide);
        }
        return selectSlides(artworkId);
    }

    public List<ArtworkSlide> listSlides(Long artworkId) {
        return listSlides(artworkId, null, null);
    }

    public List<ArtworkSlide> listSlides(Long artworkId, Long viewerId, String viewerRole) {
        if (artworkMapper != null) {
            Artwork artwork = artworkId == null ? null : artworkMapper.selectById(artworkId);
            if (artwork == null || artwork.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
            }
            if (abac != null) {
                abac.assertCanViewArtwork(viewerId, viewerRole, artwork.getAuthorUserId(),
                        artwork.getVisibility(), artwork.getModerationStatus(), artwork.getPublishStatus());
            }
        }
        return selectSlides(artworkId);
    }

    private List<ArtworkSlide> selectSlides(Long artworkId) {
        return slideMapper.selectList(new LambdaQueryWrapper<ArtworkSlide>()
                .eq(ArtworkSlide::getArtworkId, artworkId)
                .orderByAsc(ArtworkSlide::getSortOrder)
                .last("LIMIT 50"));
    }

    // 4. Fursuit Maker Showcase Directory & WIP Timeline
    @Transactional
    public FursuitMaker createMakerProfile(Long userId, String studioName, List<String> styleTags,
                                           String statusLight, String externalUrl, String bio) {
        String light = statusLight == null || statusLight.isBlank()
                ? "SHOWCASE_ONLY" : statusLight.trim().toUpperCase(Locale.ROOT);
        if (!STATUS_LIGHTS.contains(light)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported statusLight");
        }
        String url = externalUrl == null ? "" : externalUrl.trim();
        if (!url.isEmpty() && !url.matches("^https?://\\S{1,300}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "externalUrl must be an http(s) URL");
        }
        List<String> tags = cleanTagList(styleTags, "styleTags");
        String cleanStudio = cleanText(studioName, 120, "studioName", false);
        String cleanBio = cleanText(bio, 2000, "bio", true);
        String combined = cleanStudio + " " + cleanBio + " " + String.join(" ", tags);
        if (safety != null) {
            ContentSafetyGateway.SafetyCheckResult check = safety.checkText(combined);
            if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
                throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
            }
        }
        OffsetDateTime now = OffsetDateTime.now();
        FursuitMaker maker = new FursuitMaker();
        maker.setUserId(userId);
        maker.setStudioName(cleanStudio);
        maker.setStyleTags(tags);
        maker.setStatusLight(light);
        maker.setExternalUrl(url);
        maker.setBio(cleanBio);
        maker.setCreatedAt(now);
        maker.setUpdatedAt(now);
        makerMapper.insert(maker);
        return maker;
    }

    public List<FursuitMaker> listMakers() {
        return makerMapper.selectList(new LambdaQueryWrapper<FursuitMaker>()
                .orderByAsc(FursuitMaker::getStudioName)
                .last("LIMIT 100"));
    }

    @Transactional
    public FursuitWipStep addWipStep(Long fursuitId, Long makerId, String stage, String note, Long mediaId, Long userId) {
        if (fursuitId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "fursuitId is required");
        }
        String cleanStage = cleanText(stage, 32, "stage", false).toUpperCase(Locale.ROOT);
        if (!WIP_STAGES.contains(cleanStage)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported WIP stage");
        }
        String cleanNote = cleanText(note, 2000, "note", true);
        if (!cleanNote.isEmpty() && safety != null) {
            ContentSafetyGateway.SafetyCheckResult check = safety.checkText(cleanNote);
            if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
                throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
            }
        }
        if (fursuitMapper != null) {
            Fursuit fursuit = fursuitMapper.selectById(fursuitId);
            if (fursuit == null || fursuit.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
            }
            if (!Objects.equals(fursuit.getOwnerUserId(), userId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Only the fursuit owner can add WIP steps");
            }
        }
        if (makerMapper != null && makerId != null) {
            FursuitMaker maker = makerMapper.selectById(makerId);
            if (maker == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Maker profile not found");
            }
            if (!Objects.equals(maker.getUserId(), userId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Cannot attach another user's maker profile");
            }
        }
        if (mediaOwnershipGuard != null) {
            if (mediaId != null && userId == null) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Unable to verify media ownership");
            }
            mediaOwnershipGuard.assertOwned(userId, mediaId);
        }
        FursuitWipStep step = new FursuitWipStep();
        step.setFursuitId(fursuitId);
        step.setMakerId(makerId);
        step.setStage(cleanStage);
        step.setNote(cleanNote);
        step.setMediaId(mediaId);
        step.setCreatedBy(userId);
        step.setCreatedAt(OffsetDateTime.now());
        wipStepMapper.insert(step);
        return step;
    }

    public List<FursuitWipStep> listWipSteps(Long fursuitId) {
        return listWipSteps(fursuitId, null, null);
    }

    public List<FursuitWipStep> listWipSteps(Long fursuitId, Long viewerId, String viewerRole) {
        if (fursuitMapper != null) {
            Fursuit fursuit = fursuitId == null ? null : fursuitMapper.selectById(fursuitId);
            if (fursuit == null || fursuit.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
            }
            if (abac != null) {
                abac.assertCanView(viewerId, viewerRole, fursuit.getOwnerUserId(), fursuit.getVisibility(), null);
            }
        }
        return wipStepMapper.selectList(new LambdaQueryWrapper<FursuitWipStep>()
                .eq(FursuitWipStep::getFursuitId, fursuitId)
                .orderByAsc(FursuitWipStep::getCreatedAt)
                .last("LIMIT 200"));
    }

    public record SlideInput(Long mediaId, String caption, String altText) {}

    private void assertFursonaVisible(Long fursonaId, Long viewerId, String viewerRole) {
        if (fursonaMapper == null) {
            return;
        }
        Fursona fursona = fursonaId == null ? null : fursonaMapper.selectById(fursonaId);
        if (fursona == null || fursona.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        if (abac != null) {
            abac.assertCanView(viewerId, viewerRole, fursona.getOwnerUserId(), fursona.getVisibility(), null);
        } else {
            boolean privileged = viewerRole != null && PRIVILEGED_ROLES.contains(viewerRole.toUpperCase(Locale.ROOT));
            boolean owner = viewerId != null && Objects.equals(viewerId, fursona.getOwnerUserId());
            if (!privileged && !owner && !"PUBLIC".equalsIgnoreCase(fursona.getVisibility())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to view this fursona");
            }
        }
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

    private List<String> cleanTagList(List<String> tags, String field) {
        if (tags == null) {
            return List.of();
        }
        if (tags.size() > 10) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " has too many tags");
        }
        List<String> cleaned = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String raw : tags) {
            String tag = cleanText(raw, 32, field + " tag", false).toUpperCase(Locale.ROOT);
            if (seen.add(tag)) {
                cleaned.add(tag);
            }
        }
        return cleaned;
    }
}