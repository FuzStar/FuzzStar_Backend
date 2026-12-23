package com.fuzstar.backend.fursona.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.fursona.mapper.FursonaImageMapper;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursonaRelationMapper;
import com.fuzstar.backend.fursona.mapper.FursonaRevisionMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.FursonaImage;
import com.fuzstar.backend.fursona.model.FursonaRelation;
import com.fuzstar.backend.fursona.model.FursonaRevision;
import com.fuzstar.backend.gallery.mapper.ArtworkFursonaTagMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.gallery.model.ArtworkFursonaTag;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class FursonaService {

    private final FursonaMapper fursonaMapper;
    private final FursonaRevisionMapper revisionMapper;
    private final FursonaImageMapper imageMapper;
    private final FursonaRelationMapper relationMapper;
    private final ArtworkFursonaTagMapper tagMapper;
    private final ArtworkMapper artworkMapper;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;
    private final NotificationService notificationService;
    private final JsonMapper jsonMapper;

    public FursonaService(FursonaMapper fursonaMapper,
                          FursonaRevisionMapper revisionMapper,
                          FursonaImageMapper imageMapper,
                          FursonaRelationMapper relationMapper,
                          ArtworkFursonaTagMapper tagMapper,
                          ArtworkMapper artworkMapper,
                          AbacPolicyEngine abac,
                          SensitiveWordSafetyAdapter safety,
                          NotificationService notificationService,
                          JsonMapper jsonMapper) {
        this.fursonaMapper = fursonaMapper;
        this.revisionMapper = revisionMapper;
        this.imageMapper = imageMapper;
        this.relationMapper = relationMapper;
        this.tagMapper = tagMapper;
        this.artworkMapper = artworkMapper;
        this.abac = abac;
        this.safety = safety;
        this.notificationService = notificationService;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public Fursona updateWithRevision(Long id, Long ownerId, String name, String species, String subSpecies,
                                      String genderLabel, String tagline, String loreMarkdown,
                                      String colorPaletteJson, List<String> tags, String visibility,
                                      String watermarkPolicy, String designerCreditJson, String changeSummary) {
        Fursona f = requireOwned(id, ownerId);
        if (visibility != null && !List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid fursona visibility");
        }
        if (watermarkPolicy != null && !List.of("FORCE_ON", "DEFAULT_ON", "OFF").contains(watermarkPolicy)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid watermark policy");
        }
        if (colorPaletteJson != null) {
            try {
                JsonNode palette = jsonMapper.readTree(colorPaletteJson.trim());
                if (!palette.isArray()) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "colorPaletteJson must be a JSON array");
                }
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "colorPaletteJson must be valid JSON");
            }
        }
        if (designerCreditJson != null && !designerCreditJson.isBlank()) {
            try {
                JsonNode credit = jsonMapper.readTree(designerCreditJson.trim());
                if (!credit.isObject() && !credit.isArray()) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "designerCreditJson must be valid JSON object or array");
                }
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "designerCreditJson must be valid JSON");
            }
        }
        List<String> normalizedTags = tags == null ? null : tags.stream()
                .filter(t -> t != null && !t.isBlank())
                .map(String::trim)
                .distinct()
                .limit(20)
                .toList();
        if (normalizedTags != null && normalizedTags.stream().anyMatch(t -> t.length() > 32)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Tag too long");
        }
        recordRevision(f, ownerId, changeSummary == null || changeSummary.isBlank() ? "Snapshot before v" + (f.getCurrentVersion() + 1) : changeSummary);

        if (name != null && !name.isBlank()) f.setName(safety.sanitizePlainText(name));
        if (species != null && !species.isBlank()) f.setSpecies(safety.sanitizePlainText(species));
        if (subSpecies != null) f.setSubSpecies(safety.sanitizePlainText(subSpecies));
        if (genderLabel != null) f.setGenderLabel(safety.sanitizePlainText(genderLabel));
        if (tagline != null) f.setTagline(safety.sanitizePlainText(tagline));
        if (loreMarkdown != null) f.setLoreMarkdown(safety.sanitizeMarkdownText(loreMarkdown));
        if (colorPaletteJson != null) f.setColorPalette(colorPaletteJson.trim());
        if (normalizedTags != null) f.setTags(normalizedTags);
        if (visibility != null) f.setVisibility(visibility);
        if (watermarkPolicy != null) f.setWatermarkPolicy(watermarkPolicy);
        if (designerCreditJson != null) f.setDesignerCredit(designerCreditJson.trim());
        f.setCurrentVersion(f.getCurrentVersion() + 1);
        f.setUpdatedAt(OffsetDateTime.now());
        fursonaMapper.updateById(f);
        return f;
    }

    @Transactional
    public void softDelete(Long id, Long ownerId) {
        Fursona f = requireOwned(id, ownerId);
        f.setDeletedAt(OffsetDateTime.now());
        f.setUpdatedAt(OffsetDateTime.now());
        fursonaMapper.updateById(f);
    }

    public List<FursonaRevision> listRevisions(Long fursonaId, Long viewerId, String viewerRole) {
        Fursona f = requireExisting(fursonaId);
        abac.assertCanView(viewerId, viewerRole, f.getOwnerUserId(), f.getVisibility(), "APPROVED");
        return revisionMapper.selectList(new LambdaQueryWrapper<FursonaRevision>()
                .eq(FursonaRevision::getFursonaId, fursonaId)
                .orderByDesc(FursonaRevision::getVersionNumber));
    }

    @Transactional
    public FursonaImage addImage(Long fursonaId, Long ownerId, Long mediaId, String imageRole, String caption, Integer sortOrder) {
        requireOwned(fursonaId, ownerId);
        String role = imageRole == null ? "REFERENCE_SHEET" : imageRole.trim().toUpperCase();
        if (!Set.of("REFERENCE_SHEET", "ALT_VIEW", "DETAIL", "OUTFIT").contains(role)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid fursona image role");
        }
        if (caption != null && caption.length() > 300) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Caption too long");
        }
        FursonaImage img = new FursonaImage();
        img.setFursonaId(fursonaId);
        img.setMediaId(mediaId);
        img.setImageRole(role);
        img.setCaption(safety.sanitizePlainText(caption));
        img.setSortOrder(sortOrder == null ? 0 : sortOrder);
        img.setCreatedAt(OffsetDateTime.now());
        imageMapper.insert(img);
        return img;
    }

    @Transactional
    public void removeImage(Long fursonaId, Long imageId, Long ownerId) {
        requireOwned(fursonaId, ownerId);
        FursonaImage img = imageMapper.selectById(imageId);
        if (img == null || !img.getFursonaId().equals(fursonaId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona image not found");
        }
        imageMapper.deleteById(imageId);
    }

    @Transactional
    public FursonaRelation createRelation(Long sourceFursonaId, Long targetFursonaId, Long actorId,
                                          String relationType, String description) {
        Fursona source = requireOwned(sourceFursonaId, actorId);
        Fursona target = requireExisting(targetFursonaId);
        if (sourceFursonaId.equals(targetFursonaId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Cannot relate fursona to itself");
        }
        abac.assertNotBlocked(actorId, target.getOwnerUserId());
        if (!actorId.equals(target.getOwnerUserId())
                && ("PRIVATE".equals(target.getVisibility()) || "FOLLOWERS_ONLY".equals(target.getVisibility()))) {
            abac.assertCanView(actorId, null, target.getOwnerUserId(), target.getVisibility(), "APPROVED");
        }

        String status = actorId.equals(target.getOwnerUserId()) ? "APPROVED" : "PENDING";
        FursonaRelation rel = new FursonaRelation();
        rel.setSourceFursonaId(sourceFursonaId);
        rel.setTargetFursonaId(targetFursonaId);
        rel.setRelationType(relationType);
        rel.setDescription(safety.sanitizePlainText(description));
        rel.setStatus(status);
        rel.setCreatedBy(actorId);
        OffsetDateTime now = OffsetDateTime.now();
        rel.setCreatedAt(now);
        rel.setUpdatedAt(now);
        relationMapper.insert(rel);

        if ("PENDING".equals(status)) {
            notificationService.notifyUser(target.getOwnerUserId(), actorId, "FURSONA_RELATION_REQUEST",
                    "FURSONA_RELATION", rel.getId(),
                    Map.of("sourceFursonaName", source.getName(), "targetFursonaName", target.getName(), "relationType", relationType));
        }
        return rel;
    }

    @Transactional
    public FursonaRelation reviewRelation(Long relationId, Long actorId, boolean approve) {
        FursonaRelation rel = relationMapper.selectById(relationId);
        if (rel == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Relation not found");
        }
        Fursona target = requireExisting(rel.getTargetFursonaId());
        if (!target.getOwnerUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only target fursona owner can review relation");
        }
        if (!"PENDING".equals(rel.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Relation request already reviewed");
        }
        rel.setStatus(approve ? "APPROVED" : "REJECTED");
        rel.setUpdatedAt(OffsetDateTime.now());
        relationMapper.updateById(rel);
        return rel;
    }

    public Map<String, Object> getGallery(Long fursonaId, Long viewerId, String viewerRole) {
        Fursona f = requireExisting(fursonaId);
        abac.assertCanView(viewerId, viewerRole, f.getOwnerUserId(), f.getVisibility(), "APPROVED");

        List<FursonaImage> refImages = imageMapper.selectList(new LambdaQueryWrapper<FursonaImage>()
                .eq(FursonaImage::getFursonaId, fursonaId)
                .orderByAsc(FursonaImage::getSortOrder, FursonaImage::getCreatedAt));

        List<Long> artworkIds = tagMapper.selectList(new LambdaQueryWrapper<ArtworkFursonaTag>()
                        .eq(ArtworkFursonaTag::getFursonaId, fursonaId)
                        .eq(ArtworkFursonaTag::getClaimStatus, "APPROVED"))
                .stream()
                .map(ArtworkFursonaTag::getArtworkId)
                .distinct()
                .toList();

        List<Artwork> claimedArtworks = artworkIds.isEmpty() ? List.of() :
                artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                                .in(Artwork::getId, artworkIds)
                                .isNull(Artwork::getDeletedAt)
                                .orderByDesc(Artwork::getPublishedAt))
                        .stream()
                        .filter(a -> abac.canViewArtwork(viewerId, viewerRole, a.getAuthorUserId(), a.getVisibility(),
                                a.getModerationStatus(), a.getPublishStatus()))
                        .toList();

        List<FursonaRelation> relations = relationMapper.selectList(new LambdaQueryWrapper<FursonaRelation>()
                .eq(FursonaRelation::getStatus, "APPROVED")
                .and(w -> w.eq(FursonaRelation::getSourceFursonaId, fursonaId)
                        .or().eq(FursonaRelation::getTargetFursonaId, fursonaId)));

        return Map.of(
                "fursona", f,
                "referenceImages", refImages,
                "claimedArtworks", claimedArtworks,
                "relations", relations
        );
    }

    private void recordRevision(Fursona f, Long actorId, String summary) {
        Map<String, Object> snap = new LinkedHashMap<>();
        snap.put("name", f.getName());
        snap.put("species", f.getSpecies());
        snap.put("subSpecies", f.getSubSpecies());
        snap.put("genderLabel", f.getGenderLabel());
        snap.put("tagline", f.getTagline());
        snap.put("loreMarkdown", f.getLoreMarkdown());
        snap.put("colorPalette", f.getColorPalette());
        snap.put("tags", f.getTags());
        snap.put("version", f.getCurrentVersion());

        FursonaRevision rev = new FursonaRevision();
        rev.setFursonaId(f.getId());
        rev.setVersionNumber(f.getCurrentVersion());
        try {
            rev.setSnapshot(jsonMapper.writeValueAsString(snap));
        } catch (Exception e) {
            rev.setSnapshot("{}");
        }
        rev.setChangeSummary(safety.sanitizePlainText(summary));
        rev.setCreatedBy(actorId);
        rev.setCreatedAt(OffsetDateTime.now());
        revisionMapper.insert(rev);
    }

    private Fursona requireExisting(Long id) {
        Fursona f = fursonaMapper.selectById(id);
        if (f == null || f.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        return f;
    }

    private Fursona requireOwned(Long id, Long ownerId) {
        Fursona f = requireExisting(id);
        if (!f.getOwnerUserId().equals(ownerId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this fursona");
        }
        return f;
    }
}
