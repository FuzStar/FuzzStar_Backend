package com.fuzstar.backend.convention.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.convention.mapper.ConventionCheckinMapper;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.convention.model.ConventionCheckin;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ConventionService {

    private final ConventionMapper conventionMapper;
    private final ConventionCheckinMapper checkinMapper;
    private final ArtworkMapper artworkMapper;
    private final SensitiveWordSafetyAdapter safety;
    private final FursonaMapper fursonaMapper;
    private final AbacPolicyEngine abac;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;

    public ConventionService(ConventionMapper conventionMapper,
                             ConventionCheckinMapper checkinMapper,
                             ArtworkMapper artworkMapper,
                             SensitiveWordSafetyAdapter safety,
                             FursonaMapper fursonaMapper,
                             AbacPolicyEngine abac) {
        this.conventionMapper = conventionMapper;
        this.checkinMapper = checkinMapper;
        this.artworkMapper = artworkMapper;
        this.safety = safety;
        this.fursonaMapper = fursonaMapper;
        this.abac = abac;
    }

    public List<Convention> list(String city) {
        return conventionMapper.selectList(new LambdaQueryWrapper<Convention>()
                .eq(Convention::getStatus, "PUBLISHED")
                .eq(city != null && !city.isBlank(), Convention::getCity, city)
                .orderByDesc(Convention::getStartDate));
    }

    public Convention getBySlug(String slug) {
        return requireBySlug(slug);
    }

    public Convention create(Long creatorId, String rawSlug, String name, String city, String venueName,
                             LocalDate startDate, LocalDate endDate, String summary, String detailMarkdown,
                             Long coverMediaId, String officialInfoUrl) {
        String slug = rawSlug.trim().toLowerCase();
        if (!slug.matches("^[a-z0-9][a-z0-9-]{1,62}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid convention slug");
        }
        if (conventionMapper.selectCount(new LambdaQueryWrapper<Convention>()
                .eq(Convention::getSlug, slug)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "Convention slug already exists");
        }
        if (endDate.isBefore(startDate)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "endDate must not be before startDate");
        }
        if (coverMediaId != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(creatorId, coverMediaId);
        }
        String officialUrl = officialInfoUrl == null ? "" : officialInfoUrl.trim();
        if (!officialUrl.isEmpty()) {
            try {
                URI uri = URI.create(officialUrl);
                if (uri.getHost() == null || uri.getUserInfo() != null
                        || (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme()))) {
                    throw new IllegalArgumentException("bad url");
                }
            } catch (Exception e) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "officialInfoUrl must be http(s) URL");
            }
        }
        Convention c = new Convention();
        c.setSlug(slug);
        c.setName(safety.sanitizePlainText(name));
        c.setCity(safety.sanitizePlainText(city));
        c.setVenueName(safety.sanitizePlainText(venueName));
        c.setStartDate(startDate);
        c.setEndDate(endDate);
        c.setSummary(safety.sanitizePlainText(summary));
        c.setDetailMarkdown(safety.sanitizeMarkdownText(detailMarkdown));
        c.setCoverMediaId(coverMediaId);
        c.setOfficialInfoUrl(officialUrl);
        c.setStatus("PUBLISHED");
        c.setCreatedBy(creatorId);
        c.setCreatedAt(OffsetDateTime.now());
        c.setUpdatedAt(OffsetDateTime.now());
        conventionMapper.insert(c);
        return c;
    }

    public ConventionCheckin checkin(String slug, Long userId, Long fursonaId, String rawType, String note) {
        Convention c = requireBySlug(slug);
        String checkinType = rawType == null ? "ATTENDED" : rawType.trim().toUpperCase();
        if (!Set.of("INTERESTED", "ATTENDED", "FURSUITING").contains(checkinType)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid checkinType");
        }
        if (fursonaId != null) {
            Fursona f = fursonaMapper.selectById(fursonaId);
            if (f == null || f.getDeletedAt() != null || !userId.equals(f.getOwnerUserId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Fursona not found or not owned by current user");
            }
        }
        ConventionCheckin existing = checkinMapper.selectOne(new LambdaQueryWrapper<ConventionCheckin>()
                .eq(ConventionCheckin::getConventionId, c.getId())
                .eq(ConventionCheckin::getUserId, userId));
        if (existing == null) {
            existing = new ConventionCheckin();
            existing.setConventionId(c.getId());
            existing.setUserId(userId);
            existing.setFursonaId(fursonaId);
            existing.setCheckinType(checkinType);
            existing.setNote(safety.sanitizePlainText(note));
            existing.setCreatedAt(OffsetDateTime.now());
            checkinMapper.insert(existing);
        } else {
            existing.setFursonaId(fursonaId);
            existing.setCheckinType(checkinType);
            existing.setNote(safety.sanitizePlainText(note));
            checkinMapper.updateById(existing);
        }
        return existing;
    }

    public void removeCheckin(String slug, Long userId) {
        Convention c = requireBySlug(slug);
        checkinMapper.delete(new LambdaQueryWrapper<ConventionCheckin>()
                .eq(ConventionCheckin::getConventionId, c.getId())
                .eq(ConventionCheckin::getUserId, userId));
    }

    public Map<String, Object> listCheckins(String slug, Long viewerId, String role) {
        Convention c = requireBySlug(slug);
        List<ConventionCheckin> list = checkinMapper.selectList(new LambdaQueryWrapper<ConventionCheckin>()
                .eq(ConventionCheckin::getConventionId, c.getId())
                .orderByDesc(ConventionCheckin::getCreatedAt)
                .last("LIMIT 100"));
        long count = checkinMapper.selectCount(new LambdaQueryWrapper<ConventionCheckin>()
                .eq(ConventionCheckin::getConventionId, c.getId()));
        List<Map<String, Object>> items = new ArrayList<>();
        for (ConventionCheckin checkin : list) {
            boolean visible = true;
            if (checkin.getFursonaId() != null) {
                Fursona f = fursonaMapper.selectById(checkin.getFursonaId());
                visible = f != null && f.getDeletedAt() == null
                        && abac.canView(viewerId, role, f.getOwnerUserId(), f.getVisibility(), "APPROVED");
            }
            if (!visible) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("fursonaId", checkin.getFursonaId());
            item.put("checkinType", checkin.getCheckinType());
            item.put("note", checkin.getNote());
            item.put("createdAt", checkin.getCreatedAt());
            items.add(item);
        }
        return Map.of("total", count, "items", items);
    }

    public List<Artwork> listArtworks(String slug) {
        Convention c = requireBySlug(slug);
        return artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getConventionId, c.getId())
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getPublishedAt)
                .last("LIMIT 50"));
    }

    private Convention requireBySlug(String slug) {
        Convention c = conventionMapper.selectOne(new LambdaQueryWrapper<Convention>()
                .eq(Convention::getSlug, slug)
                .eq(Convention::getStatus, "PUBLISHED"));
        if (c == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Convention not found");
        }
        return c;
    }
}
