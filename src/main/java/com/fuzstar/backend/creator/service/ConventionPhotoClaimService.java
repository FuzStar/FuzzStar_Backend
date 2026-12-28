package com.fuzstar.backend.creator.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.creator.mapper.ConventionPhotoClaimMapper;
import com.fuzstar.backend.creator.model.ConventionPhotoClaim;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.social.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Service
public class ConventionPhotoClaimService {

    private final ConventionPhotoClaimMapper claimMapper;
    private final ArtworkMapper artworkMapper;
    private final DynamicConfigService configService;
    @Autowired(required = false)
    private NotificationService notificationService;

    public ConventionPhotoClaimService(ConventionPhotoClaimMapper claimMapper,
                                       ArtworkMapper artworkMapper,
                                       DynamicConfigService configService) {
        this.claimMapper = claimMapper;
        this.artworkMapper = artworkMapper;
        this.configService = configService;
    }

    @Transactional
    public ConventionPhotoClaim claimPhoto(Long claimerUserId, Long artworkId, Long conventionId,
                                           Long fursonaId, Long fursuitId, String spotLabel) {
        assertEnabled();
        Artwork art = artworkMapper.selectById(artworkId);
        if (art == null || art.getDeletedAt() != null
                || !"PUBLIC".equalsIgnoreCase(art.getVisibility())
                || !"PUBLISHED".equalsIgnoreCase(art.getPublishStatus())
                || !"APPROVED".equalsIgnoreCase(art.getModerationStatus())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Public artwork not found");
        }
        Long existing = claimMapper.selectCount(new LambdaQueryWrapper<ConventionPhotoClaim>()
                .eq(ConventionPhotoClaim::getArtworkId, artworkId)
                .eq(ConventionPhotoClaim::getClaimerUserId, claimerUserId)
                .in(ConventionPhotoClaim::getStatus, List.of("PENDING", "APPROVED")));
        if (existing != null && existing > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "Photo claim already exists");
        }
        ConventionPhotoClaim row = new ConventionPhotoClaim();
        row.setArtworkId(artworkId);
        row.setConventionId(conventionId != null ? conventionId : art.getConventionId());
        row.setPhotographerUserId(art.getAuthorUserId());
        row.setClaimerUserId(claimerUserId);
        row.setFursonaId(fursonaId);
        row.setFursuitId(fursuitId);
        row.setSpotLabel(spotLabel == null ? "" : spotLabel.trim());
        row.setStatus("PENDING");
        row.setCreatedAt(OffsetDateTime.now());
        claimMapper.insert(row);
        if (notificationService != null) {
            notificationService.notifyUser(art.getAuthorUserId(), claimerUserId, "PHOTO_CLAIM_REQUESTED",
                    "ARTWORK", artworkId, Map.of("claimId", String.valueOf(row.getId())));
        }
        return row;
    }

    @Transactional
    public ConventionPhotoClaim reviewClaim(Long claimId, Long photographerUserId, boolean approve) {
        assertEnabled();
        ConventionPhotoClaim row = claimMapper.selectById(claimId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Photo claim not found");
        }
        if (!photographerUserId.equals(row.getPhotographerUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the photographer can review this photo claim");
        }
        if (!"PENDING".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Photo claim is already " + row.getStatus());
        }
        row.setStatus(approve ? "APPROVED" : "REJECTED");
        row.setReviewedAt(OffsetDateTime.now());
        claimMapper.updateById(row);
        if (notificationService != null) {
            notificationService.notifyUser(row.getClaimerUserId(), photographerUserId,
                    approve ? "PHOTO_CLAIM_APPROVED" : "PHOTO_CLAIM_REJECTED",
                    "ARTWORK", row.getArtworkId(), Map.of("claimId", String.valueOf(row.getId())));
        }
        return row;
    }

    public List<ConventionPhotoClaim> listPendingForPhotographer(Long photographerUserId) {
        assertEnabled();
        return claimMapper.selectList(new LambdaQueryWrapper<ConventionPhotoClaim>()
                .eq(ConventionPhotoClaim::getPhotographerUserId, photographerUserId)
                .eq(ConventionPhotoClaim::getStatus, "PENDING")
                .orderByDesc(ConventionPhotoClaim::getCreatedAt)
                .last("LIMIT 100"));
    }

    public List<ConventionPhotoClaim> listApprovedForFursuit(Long fursuitId) {
        assertEnabled();
        return claimMapper.selectList(new LambdaQueryWrapper<ConventionPhotoClaim>()
                .eq(ConventionPhotoClaim::getFursuitId, fursuitId)
                .eq(ConventionPhotoClaim::getStatus, "APPROVED")
                .orderByDesc(ConventionPhotoClaim::getReviewedAt)
                .last("LIMIT 100"));
    }

    private void assertEnabled() {
        if (!configService.getBoolean("feature.photo_claims.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Photo claims are currently disabled");
        }
    }
}
