package com.fuzstar.backend.gallery.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.gallery.mapper.AlbumArtworkMapper;
import com.fuzstar.backend.gallery.mapper.AlbumMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkFursonaTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkFursuitTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMediaMapper;
import com.fuzstar.backend.gallery.model.Album;
import com.fuzstar.backend.gallery.model.AlbumArtwork;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkFursonaTag;
import com.fuzstar.backend.gallery.model.ArtworkFursuitTag;
import com.fuzstar.backend.gallery.model.ArtworkMedia;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/v1/artworks")
@Tag(name = "Batch Gallery & Album Import")
public class BatchGalleryController {

    private final ArtworkMapper artworkMapper;
    private final ArtworkMediaMapper artworkMediaMapper;
    private final ArtworkFursonaTagMapper fursonaTagMapper;
    private final ArtworkFursuitTagMapper fursuitTagMapper;
    private final AlbumMapper albumMapper;
    private final AlbumArtworkMapper albumArtworkMapper;
    private final MediaOwnershipGuard mediaOwnershipGuard;
    private final DynamicConfigService configService;

    public BatchGalleryController(ArtworkMapper artworkMapper,
                                  ArtworkMediaMapper artworkMediaMapper,
                                  ArtworkFursonaTagMapper fursonaTagMapper,
                                  ArtworkFursuitTagMapper fursuitTagMapper,
                                  AlbumMapper albumMapper,
                                  AlbumArtworkMapper albumArtworkMapper,
                                  MediaOwnershipGuard mediaOwnershipGuard,
                                  DynamicConfigService configService) {
        this.artworkMapper = artworkMapper;
        this.artworkMediaMapper = artworkMediaMapper;
        this.fursonaTagMapper = fursonaTagMapper;
        this.fursuitTagMapper = fursuitTagMapper;
        this.albumMapper = albumMapper;
        this.albumArtworkMapper = albumArtworkMapper;
        this.mediaOwnershipGuard = mediaOwnershipGuard;
        this.configService = configService;
    }

    @PostMapping("/batch-import")
    @RequireFeature(configKey = "feature.batch_import.enabled", penaltyFeature = "CREATE_ARTWORK", blockWhenMuted = true)
    @Transactional
    @Operation(summary = "Batch import uploaded mediaIds into artworks, optional album, and bulk fursona/fursuit tags")
    public ApiResponse<List<Artwork>> batchImport(@Valid @RequestBody BatchImportRequest req,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        if (configService.getBoolean("moderation.require_human_created_declaration")
                && !Boolean.TRUE.equals(req.humanCreatedDeclared())) {
            throw new BusinessException(ErrorCode.HUMAN_DECLARATION_REQUIRED);
        }
        if (req.mediaIds().size() > 30) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Max 30 images per batch import");
        }
        if (req.albumId() != null) {
            Album album = albumMapper.selectById(req.albumId());
            if (album == null || album.getDeletedAt() != null || !principal.userId().equals(album.getOwnerUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Target album not found or not owned");
            }
        }
        String kind = req.kind() == null ? "CON_PHOTO" : req.kind();
        String license = req.licenseCode() == null || req.licenseCode().isBlank()
                ? "ALL_RIGHTS_RESERVED" : req.licenseCode().trim().toUpperCase();
        String modStatus = "REVIEW_THEN_POST".equals(configService.getString("moderation.mode")) ? "PENDING" : "APPROVED";
        OffsetDateTime now = OffsetDateTime.now();

        List<Artwork> created = new ArrayList<>();
        for (int i = 0; i < req.mediaIds().size(); i++) {
            Long mediaId = req.mediaIds().get(i);
            mediaOwnershipGuard.assertOwned(principal.userId(), mediaId);

            Artwork a = new Artwork();
            a.setAuthorUserId(principal.userId());
            a.setKind(kind);
            a.setTitle((req.titlePrefix() == null || req.titlePrefix().isBlank() ? "Photo" : req.titlePrefix().trim())
                    + " #" + (i + 1));
            a.setDescription(req.description() == null ? "" : req.description());
            a.setCreatorCredits("[]");
            a.setIsHumanCreatedDeclared(true);
            a.setConventionId(req.conventionId());
            a.setTags(req.tags() == null ? List.of() : req.tags());
            a.setVisibility("PUBLIC");
            a.setModerationStatus(modStatus);
            a.setPublishStatus("PUBLISHED");
            a.setLicenseCode(license);
            a.setNoAiTraining(req.noAiTraining() == null || req.noAiTraining());
            a.setCommentsDisabled(false);
            a.setLikeCount(0);
            a.setBookmarkCount(0);
            a.setCommentCount(0);
            a.setPublishedAt(now);
            a.setCreatedAt(now);
            a.setUpdatedAt(now);
            artworkMapper.insert(a);

            ArtworkMedia am = new ArtworkMedia();
            am.setArtworkId(a.getId());
            am.setMediaId(mediaId);
            am.setSortOrder(0);
            am.setCreatedAt(now);
            artworkMediaMapper.insert(am);

            if (req.albumId() != null) {
                AlbumArtwork aa = new AlbumArtwork();
                aa.setAlbumId(req.albumId());
                aa.setArtworkId(a.getId());
                aa.setSortOrder(i);
                aa.setCreatedAt(now);
                albumArtworkMapper.insert(aa);
            }
            if (req.taggedFursonaIds() != null) {
                for (Long fid : req.taggedFursonaIds().stream().distinct().limit(10).toList()) {
                    ArtworkFursonaTag ft = new ArtworkFursonaTag();
                    ft.setArtworkId(a.getId());
                    ft.setFursonaId(fid);
                    ft.setTaggedByUserId(principal.userId());
                    ft.setClaimStatus("PENDING");
                    ft.setCreatedAt(now);
                    fursonaTagMapper.insert(ft);
                }
            }
            if (req.taggedFursuitIds() != null) {
                for (Long sid : req.taggedFursuitIds().stream().distinct().limit(10).toList()) {
                    ArtworkFursuitTag st = new ArtworkFursuitTag();
                    st.setArtworkId(a.getId());
                    st.setFursuitId(sid);
                    st.setTaggedByUserId(principal.userId());
                    st.setClaimStatus("PENDING");
                    st.setCreatedAt(now);
                    fursuitTagMapper.insert(st);
                }
            }
            created.add(a);
        }
        return ApiResponse.ok(created);
    }

    public record BatchImportRequest(
            @NotEmpty List<Long> mediaIds,
            Long albumId,
            Long conventionId,
            String kind,
            String titlePrefix,
            String description,
            List<String> tags,
            String licenseCode,
            Boolean noAiTraining,
            @NotNull Boolean humanCreatedDeclared,
            List<Long> taggedFursonaIds,
            List<Long> taggedFursuitIds
    ) {}
}
