package com.fuzstar.backend.media.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.ecosystem.mapper.FursonaColorPaletteMapper;
import com.fuzstar.backend.ecosystem.model.FursonaColorPalette;
import com.fuzstar.backend.engagement.mapper.ArtworkSlideMapper;
import com.fuzstar.backend.engagement.model.ArtworkSlide;
import com.fuzstar.backend.fursona.mapper.FursonaImageMapper;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursonaRefHotspotMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.FursonaImage;
import com.fuzstar.backend.fursona.model.FursonaRefHotspot;
import com.fuzstar.backend.gallery.mapper.AlbumMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMediaMapper;
import com.fuzstar.backend.gallery.model.Album;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkMedia;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.media.model.MediaAsset;
import com.fuzstar.backend.platform.mapper.FursonaAltFormMapper;
import com.fuzstar.backend.platform.model.FursonaAltForm;
import com.fuzstar.backend.prompt.mapper.CommunityPromptMapper;
import com.fuzstar.backend.prompt.model.CommunityPrompt;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.world.mapper.WorldMapper;
import com.fuzstar.backend.world.model.World;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Reference-based authorization for media presigned URL delivery.
 * A non-owner may only obtain a URL when the media is approved AND referenced by at least one
 * public/visible domain object (published artwork, visible fursona, visible album/world, etc.).
 */
@Service
public class MediaAccessGuard {

    private static final int MAX_REFS_PER_TABLE = 10;

    private final AbacPolicyEngine abac;
    private final ArtworkMediaMapper artworkMediaMapper;
    private final ArtworkMapper artworkMapper;
    private final FursonaImageMapper fursonaImageMapper;
    private final FursonaRefHotspotMapper hotspotMapper;
    private final FursonaMapper fursonaMapper;
    private final AlbumMapper albumMapper;
    private final WorldMapper worldMapper;
    private final ConventionMapper conventionMapper;
    private final CommunityPromptMapper promptMapper;
    private final UserMapper userMapper;
    private final UserPrivacySettingMapper privacyMapper;
    @Autowired(required = false)
    private ArtworkSlideMapper artworkSlideMapper;
    @Autowired(required = false)
    private FursonaAltFormMapper fursonaAltFormMapper;
    @Autowired(required = false)
    private FursonaColorPaletteMapper fursonaColorPaletteMapper;

    public MediaAccessGuard(AbacPolicyEngine abac,
                            ArtworkMediaMapper artworkMediaMapper,
                            ArtworkMapper artworkMapper,
                            FursonaImageMapper fursonaImageMapper,
                            FursonaRefHotspotMapper hotspotMapper,
                            FursonaMapper fursonaMapper,
                            AlbumMapper albumMapper,
                            WorldMapper worldMapper,
                            ConventionMapper conventionMapper,
                            CommunityPromptMapper promptMapper,
                            UserMapper userMapper,
                            UserPrivacySettingMapper privacyMapper) {
        this.abac = abac;
        this.artworkMediaMapper = artworkMediaMapper;
        this.artworkMapper = artworkMapper;
        this.fursonaImageMapper = fursonaImageMapper;
        this.hotspotMapper = hotspotMapper;
        this.fursonaMapper = fursonaMapper;
        this.albumMapper = albumMapper;
        this.worldMapper = worldMapper;
        this.conventionMapper = conventionMapper;
        this.promptMapper = promptMapper;
        this.userMapper = userMapper;
        this.privacyMapper = privacyMapper;
    }

    public void assertCanView(MediaAsset asset, Long viewerId, String viewerRole) {
        if (asset == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Media not found");
        }
        boolean privileged = (viewerId != null && viewerId.equals(asset.getOwnerUserId()))
                || "ADMIN".equals(viewerRole) || "MODERATOR".equals(viewerRole);
        if (privileged) {
            return;
        }
        if (asset.getModerationStatus() != null && !"APPROVED".equals(asset.getModerationStatus())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Media is not publicly visible");
        }
        Long mediaId = asset.getId();

        List<ArtworkMedia> artworkLinks = artworkMediaMapper.selectList(new LambdaQueryWrapper<ArtworkMedia>()
                .eq(ArtworkMedia::getMediaId, mediaId)
                .last("LIMIT " + MAX_REFS_PER_TABLE));
        if (artworkLinks != null) {
            for (ArtworkMedia link : artworkLinks) {
                Artwork art = artworkMapper.selectById(link.getArtworkId());
                if (art != null && art.getDeletedAt() == null
                        && abac.canViewArtwork(viewerId, viewerRole, art.getAuthorUserId(), art.getVisibility(),
                        art.getModerationStatus(), art.getPublishStatus())) {
                    return;
                }
            }
        }

        List<FursonaImage> fursonaImages = fursonaImageMapper.selectList(new LambdaQueryWrapper<FursonaImage>()
                .eq(FursonaImage::getMediaId, mediaId)
                .last("LIMIT " + MAX_REFS_PER_TABLE));
        if (fursonaImages != null) {
            for (FursonaImage image : fursonaImages) {
                if (canViewFursona(image.getFursonaId(), viewerId, viewerRole)) {
                    return;
                }
            }
        }
        List<FursonaRefHotspot> hotspots = hotspotMapper.selectList(new LambdaQueryWrapper<FursonaRefHotspot>()
                .eq(FursonaRefHotspot::getMediaId, mediaId)
                .last("LIMIT " + MAX_REFS_PER_TABLE));
        if (hotspots != null) {
            for (FursonaRefHotspot hotspot : hotspots) {
                if (canViewFursona(hotspot.getFursonaId(), viewerId, viewerRole)) {
                    return;
                }
            }
        }

        List<Album> albums = albumMapper.selectList(new LambdaQueryWrapper<Album>()
                .eq(Album::getCoverMediaId, mediaId)
                .isNull(Album::getDeletedAt)
                .last("LIMIT " + MAX_REFS_PER_TABLE));
        if (albums != null) {
            for (Album album : albums) {
                if (abac.canView(viewerId, viewerRole, album.getOwnerUserId(), album.getVisibility(), "APPROVED")) {
                    return;
                }
            }
        }

        List<World> worlds = worldMapper.selectList(new LambdaQueryWrapper<World>()
                .eq(World::getCoverMediaId, mediaId)
                .isNull(World::getDeletedAt)
                .last("LIMIT " + MAX_REFS_PER_TABLE));
        if (worlds != null) {
            for (World world : worlds) {
                if (abac.canView(viewerId, viewerRole, world.getOwnerUserId(), world.getVisibility(), "APPROVED")) {
                    return;
                }
            }
        }

        List<Convention> conventions = conventionMapper.selectList(new LambdaQueryWrapper<Convention>()
                .eq(Convention::getCoverMediaId, mediaId)
                .eq(Convention::getStatus, "PUBLISHED")
                .last("LIMIT " + MAX_REFS_PER_TABLE));
        if (conventions != null && !conventions.isEmpty()) {
            return;
        }

        List<CommunityPrompt> prompts = promptMapper.selectList(new LambdaQueryWrapper<CommunityPrompt>()
                .eq(CommunityPrompt::getCoverMediaId, mediaId)
                .eq(CommunityPrompt::getStatus, "PUBLISHED")
                .last("LIMIT " + MAX_REFS_PER_TABLE));
        if (prompts != null && !prompts.isEmpty()) {
            return;
        }

        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .eq(User::getStatus, "ACTIVE")
                .isNull(User::getDeletedAt)
                .and(w -> w.eq(User::getAvatarMediaId, mediaId).or().eq(User::getBannerMediaId, mediaId))
                .last("LIMIT " + MAX_REFS_PER_TABLE));
        if (users != null) {
            for (User user : users) {
                UserPrivacySetting privacy = privacyMapper.selectById(user.getId());
                String visibility = privacy == null || privacy.getProfileVisibility() == null
                        ? "PUBLIC" : privacy.getProfileVisibility();
                if (abac.canView(viewerId, viewerRole, user.getId(), visibility, "APPROVED")) {
                    return;
                }
            }
        }

        if (artworkSlideMapper != null) {
            List<ArtworkSlide> slides = artworkSlideMapper.selectList(new LambdaQueryWrapper<ArtworkSlide>()
                    .eq(ArtworkSlide::getMediaId, mediaId)
                    .last("LIMIT " + MAX_REFS_PER_TABLE));
            if (slides != null) {
                for (ArtworkSlide slide : slides) {
                    Artwork art = artworkMapper.selectById(slide.getArtworkId());
                    if (art != null && art.getDeletedAt() == null
                            && abac.canViewArtwork(viewerId, viewerRole, art.getAuthorUserId(),
                            art.getVisibility(), art.getModerationStatus(), art.getPublishStatus())) {
                        return;
                    }
                }
            }
        }

        if (fursonaAltFormMapper != null) {
            List<FursonaAltForm> altForms = fursonaAltFormMapper.selectList(new LambdaQueryWrapper<FursonaAltForm>()
                    .eq(FursonaAltForm::getRefMediaId, mediaId)
                    .last("LIMIT " + MAX_REFS_PER_TABLE));
            if (altForms != null) {
                for (FursonaAltForm form : altForms) {
                    if (canViewFursona(form.getFursonaId(), viewerId, viewerRole)) {
                        return;
                    }
                }
            }
        }

        if (fursonaColorPaletteMapper != null) {
            List<FursonaColorPalette> palettes = fursonaColorPaletteMapper.selectList(new LambdaQueryWrapper<FursonaColorPalette>()
                    .eq(FursonaColorPalette::getSourceMediaId, mediaId)
                    .last("LIMIT " + MAX_REFS_PER_TABLE));
            if (palettes != null) {
                for (FursonaColorPalette palette : palettes) {
                    if (canViewFursona(palette.getFursonaId(), viewerId, viewerRole)) {
                        return;
                    }
                }
            }
        }

        throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to view this media");
    }

    private boolean canViewFursona(Long fursonaId, Long viewerId, String viewerRole) {
        if (fursonaId == null) {
            return false;
        }
        Fursona f = fursonaMapper.selectById(fursonaId);
        return f != null && f.getDeletedAt() == null
                && abac.canView(viewerId, viewerRole, f.getOwnerUserId(), f.getVisibility(), "APPROVED");
    }
}
