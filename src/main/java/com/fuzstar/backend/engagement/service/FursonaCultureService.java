package com.fuzstar.backend.engagement.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.engagement.mapper.*;
import com.fuzstar.backend.engagement.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class FursonaCultureService {

    private final FursonaRelationshipMapper relationshipMapper;
    private final FursonaGiftArtMapper giftArtMapper;
    private final ArtworkSlideMapper slideMapper;
    private final FursuitMakerMapper makerMapper;
    private final FursuitWipStepMapper wipStepMapper;
    private final DynamicConfigService configService;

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
        if (sourceFursonaId.equals(targetFursonaId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Cannot relate a fursona to itself");
        }
        OffsetDateTime now = OffsetDateTime.now();
        FursonaRelationship rel = new FursonaRelationship();
        rel.setSourceFursonaId(sourceFursonaId);
        rel.setTargetFursonaId(targetFursonaId);
        rel.setRelationType(relationType.trim().toUpperCase(Locale.ROOT));
        rel.setNote(note == null ? "" : note.trim());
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
        rel.setStatus(accept ? "ACCEPTED" : "REJECTED");
        rel.setRespondedBy(responderId);
        rel.setUpdatedAt(OffsetDateTime.now());
        relationshipMapper.updateById(rel);
        return rel;
    }

    public List<FursonaRelationship> listAcceptedRelationships(Long fursonaId) {
        return relationshipMapper.selectList(new LambdaQueryWrapper<FursonaRelationship>()
                .eq(FursonaRelationship::getStatus, "ACCEPTED")
                .and(w -> w.eq(FursonaRelationship::getSourceFursonaId, fursonaId)
                        .or().eq(FursonaRelationship::getTargetFursonaId, fursonaId)));
    }

    // 2. Gift Art / Character Gallery
    @Transactional
    public FursonaGiftArt tagGiftArt(Long artworkId, Long fursonaId, Long artistId, String note) {
        if (!configService.getBoolean("feature.gift_art.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Gift art tagging is disabled");
        }
        FursonaGiftArt gift = new FursonaGiftArt();
        gift.setArtworkId(artworkId);
        gift.setFursonaId(fursonaId);
        gift.setArtistId(artistId);
        gift.setNote(note == null ? "" : note.trim());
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
        gift.setStatus(approve ? "APPROVED" : "REJECTED");
        gift.setReviewedBy(reviewerId);
        gift.setReviewedAt(OffsetDateTime.now());
        giftArtMapper.updateById(gift);
        return gift;
    }

    public List<FursonaGiftArt> listApprovedGiftArts(Long fursonaId) {
        return giftArtMapper.selectList(new LambdaQueryWrapper<FursonaGiftArt>()
                .eq(FursonaGiftArt::getFursonaId, fursonaId)
                .eq(FursonaGiftArt::getStatus, "APPROVED")
                .orderByDesc(FursonaGiftArt::getCreatedAt));
    }

    // 3. Multi-Image Artwork Slides + Alt-Text
    @Transactional
    public List<ArtworkSlide> replaceSlides(Long artworkId, List<SlideInput> inputs) {
        int maxSlides = Math.max(1, configService.getInt("engagement.artwork.max_slides"));
        if (inputs == null || inputs.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Slides must not be empty");
        }
        if (inputs.size() > maxSlides) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Too many slides; max allowed is " + maxSlides);
        }
        slideMapper.delete(new LambdaQueryWrapper<ArtworkSlide>().eq(ArtworkSlide::getArtworkId, artworkId));
        OffsetDateTime now = OffsetDateTime.now();
        int idx = 0;
        for (SlideInput in : inputs) {
            ArtworkSlide slide = new ArtworkSlide();
            slide.setArtworkId(artworkId);
            slide.setMediaId(in.mediaId());
            slide.setSortOrder(idx++);
            slide.setCaption(in.caption() == null ? "" : in.caption().trim());
            slide.setAltText(in.altText() == null ? "" : in.altText().trim());
            slide.setCreatedAt(now);
            slideMapper.insert(slide);
        }
        return listSlides(artworkId);
    }

    public List<ArtworkSlide> listSlides(Long artworkId) {
        return slideMapper.selectList(new LambdaQueryWrapper<ArtworkSlide>()
                .eq(ArtworkSlide::getArtworkId, artworkId)
                .orderByAsc(ArtworkSlide::getSortOrder));
    }

    // 4. Fursuit Maker Showcase Directory & WIP Timeline
    @Transactional
    public FursuitMaker createMakerProfile(Long userId, String studioName, List<String> styleTags,
                                           String statusLight, String externalUrl, String bio) {
        OffsetDateTime now = OffsetDateTime.now();
        FursuitMaker maker = new FursuitMaker();
        maker.setUserId(userId);
        maker.setStudioName(studioName.trim());
        maker.setStyleTags(styleTags == null ? List.of() : styleTags);
        maker.setStatusLight(statusLight == null || statusLight.isBlank() ? "SHOWCASE_ONLY" : statusLight.trim().toUpperCase(Locale.ROOT));
        maker.setExternalUrl(externalUrl == null ? "" : externalUrl.trim());
        maker.setBio(bio == null ? "" : bio.trim());
        maker.setCreatedAt(now);
        maker.setUpdatedAt(now);
        makerMapper.insert(maker);
        return maker;
    }

    public List<FursuitMaker> listMakers() {
        return makerMapper.selectList(new LambdaQueryWrapper<FursuitMaker>().orderByAsc(FursuitMaker::getStudioName));
    }

    @Transactional
    public FursuitWipStep addWipStep(Long fursuitId, Long makerId, String stage, String note, Long mediaId, Long userId) {
        FursuitWipStep step = new FursuitWipStep();
        step.setFursuitId(fursuitId);
        step.setMakerId(makerId);
        step.setStage(stage.trim().toUpperCase(Locale.ROOT));
        step.setNote(note == null ? "" : note.trim());
        step.setMediaId(mediaId);
        step.setCreatedBy(userId);
        step.setCreatedAt(OffsetDateTime.now());
        wipStepMapper.insert(step);
        return step;
    }

    public List<FursuitWipStep> listWipSteps(Long fursuitId) {
        return wipStepMapper.selectList(new LambdaQueryWrapper<FursuitWipStep>()
                .eq(FursuitWipStep::getFursuitId, fursuitId)
                .orderByAsc(FursuitWipStep::getCreatedAt));
    }

    public record SlideInput(Long mediaId, String caption, String altText) {}
}
