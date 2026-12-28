package com.fuzstar.backend.developer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.convention.mapper.ConventionMapper;
import com.fuzstar.backend.convention.model.Convention;
import com.fuzstar.backend.developer.model.DeveloperApiKey;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class OpenApiService {

    private final DeveloperPortalService developerPortalService;
    private final ArtworkMapper artworkMapper;
    private final FursonaMapper fursonaMapper;
    private final ConventionMapper conventionMapper;
    @Autowired(required = false)
    private DeveloperApiKeyRateLimiter rateLimiter;

    public OpenApiService(DeveloperPortalService developerPortalService,
                          ArtworkMapper artworkMapper,
                          FursonaMapper fursonaMapper,
                          ConventionMapper conventionMapper) {
        this.developerPortalService = developerPortalService;
        this.artworkMapper = artworkMapper;
        this.fursonaMapper = fursonaMapper;
        this.conventionMapper = conventionMapper;
    }

    public List<Artwork> artworks(String apiKey, int limit, HttpServletResponse response) {
        DeveloperApiKey key = developerPortalService.authenticateApiKey(apiKey, "read:artworks");
        applyRateLimitHeaders(key, response);
        int safe = Math.max(1, Math.min(50, limit));
        return artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getVisibility, "PUBLIC")
                .eq(Artwork::getModerationStatus, "APPROVED")
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .orderByDesc(Artwork::getCreatedAt)
                .last("LIMIT " + safe));
    }

    public Fursona fursona(String apiKey, Long id, HttpServletResponse response) {
        DeveloperApiKey key = developerPortalService.authenticateApiKey(apiKey, "read:fursonas");
        applyRateLimitHeaders(key, response);
        Fursona f = fursonaMapper.selectById(id);
        if (f == null || f.getDeletedAt() != null || !"PUBLIC".equalsIgnoreCase(f.getVisibility())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Public fursona not found");
        }
        return f;
    }

    public List<Convention> conventions(String apiKey, int limit, HttpServletResponse response) {
        DeveloperApiKey key = developerPortalService.authenticateApiKey(apiKey, "read:conventions");
        applyRateLimitHeaders(key, response);
        int safe = Math.max(1, Math.min(50, limit));
        return conventionMapper.selectList(new LambdaQueryWrapper<Convention>()
                .eq(Convention::getStatus, "PUBLISHED")
                .orderByDesc(Convention::getStartDate)
                .last("LIMIT " + safe));
    }

    private void applyRateLimitHeaders(DeveloperApiKey key, HttpServletResponse response) {
        if (rateLimiter == null || response == null || key == null) {
            return;
        }
        int limit = key.getRateLimitPerMin() == null ? 60 : key.getRateLimitPerMin();
        DeveloperApiKeyRateLimiter.RateLimitResult res = rateLimiter.consume(key.getId(), limit);
        response.setHeader("X-RateLimit-Limit", String.valueOf(res.limit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(res.remaining()));
    }
}
