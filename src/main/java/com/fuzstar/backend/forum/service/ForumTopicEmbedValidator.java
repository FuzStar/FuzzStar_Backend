package com.fuzstar.backend.forum.service;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.gallery.mapper.AlbumMapper;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Album;
import com.fuzstar.backend.gallery.model.Artwork;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Validates and serializes embedded reference cards (fursona/fursuit/convention/artwork/album)
 * for forum topics, enforcing fail-closed visibility checks.
 */
final class ForumTopicEmbedValidator {

    private static final Set<String> EMBED_TYPES = Set.of("FURSONA", "FURSUIT", "CONVENTION", "ARTWORK", "ALBUM");

    private ForumTopicEmbedValidator() {}

    static String validateAndSerialize(List<Map<String, Object>> refs, Long authorUserId,
                                       JsonMapper jsonMapper,
                                       FursonaMapper fursonaMapper,
                                       FursuitMapper fursuitMapper,
                                       ConventionMapper conventionMapper,
                                       ArtworkMapper artworkMapper,
                                       AlbumMapper albumMapper) {
        if (refs == null || refs.isEmpty()) {
            return "[]";
        }
        if (refs.size() > 6) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Maximum 6 embedded cards allowed");
        }
        List<Map<String, Object>> clean = new ArrayList<>();
        for (Map<String, Object> ref : refs) {
            String type = ref.get("type") == null ? "" : String.valueOf(ref.get("type")).trim().toUpperCase(Locale.ROOT);
            Object rawId = ref.get("id");
            if (!EMBED_TYPES.contains(type) || rawId == null || String.valueOf(rawId).isBlank()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid embedded reference card");
            }
            Long targetId;
            try {
                targetId = Long.parseLong(String.valueOf(rawId).trim());
            } catch (NumberFormatException e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Embedded reference id must be numeric");
            }
            if (targetId <= 0) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Embedded reference id must be positive");
            }
            validateTarget(type, targetId, authorUserId,
                    fursonaMapper, fursuitMapper, conventionMapper, artworkMapper, albumMapper);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("type", type);
            item.put("id", String.valueOf(targetId));
            if (ref.get("label") != null) {
                item.put("label", String.valueOf(ref.get("label")).trim());
            }
            clean.add(item);
        }
        try {
            return jsonMapper.writeValueAsString(clean);
        } catch (Exception e) {
            return "[]";
        }
    }

    private static void validateTarget(String type, Long targetId, Long authorUserId,
                                       FursonaMapper fursonaMapper,
                                       FursuitMapper fursuitMapper,
                                       ConventionMapper conventionMapper,
                                       ArtworkMapper artworkMapper,
                                       AlbumMapper albumMapper) {
        switch (type) {
            case "FURSONA" -> {
                if (fursonaMapper == null) return;
                Fursona f = fursonaMapper.selectById(targetId);
                if (f == null || f.getDeletedAt() != null) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "Embedded fursona not found");
                }
                if (!"PUBLIC".equalsIgnoreCase(f.getVisibility()) && !Objects.equals(f.getOwnerUserId(), authorUserId)) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Embedded fursona is not publicly visible");
                }
            }
            case "FURSUIT" -> {
                if (fursuitMapper == null) return;
                Fursuit s = fursuitMapper.selectById(targetId);
                if (s == null || s.getDeletedAt() != null) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "Embedded fursuit not found");
                }
                if (!"PUBLIC".equalsIgnoreCase(s.getVisibility()) && !Objects.equals(s.getOwnerUserId(), authorUserId)) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Embedded fursuit is not publicly visible");
                }
            }
            case "CONVENTION" -> {
                if (conventionMapper == null) return;
                Convention c = conventionMapper.selectById(targetId);
                if (c == null || !"PUBLISHED".equalsIgnoreCase(c.getStatus())) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "Embedded convention not found");
                }
            }
            case "ARTWORK" -> {
                if (artworkMapper == null) return;
                Artwork a = artworkMapper.selectById(targetId);
                if (a == null || a.getDeletedAt() != null) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "Embedded artwork not found");
                }
                boolean isOwner = Objects.equals(a.getAuthorUserId(), authorUserId);
                boolean publiclyVisible = "PUBLIC".equalsIgnoreCase(a.getVisibility())
                        && "APPROVED".equalsIgnoreCase(a.getModerationStatus())
                        && (a.getPublishStatus() == null || "PUBLISHED".equalsIgnoreCase(a.getPublishStatus()));
                if (!publiclyVisible && !isOwner) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Embedded artwork is not publicly visible");
                }
            }
            case "ALBUM" -> {
                if (albumMapper == null) return;
                Album al = albumMapper.selectById(targetId);
                if (al == null || al.getDeletedAt() != null) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "Embedded album not found");
                }
                if (!"PUBLIC".equalsIgnoreCase(al.getVisibility()) && !Objects.equals(al.getOwnerUserId(), authorUserId)) {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Embedded album is not publicly visible");
                }
            }
            default -> throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported embedded reference type");
        }
    }
}
