package com.fuzstar.backend.prompt.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.prompt.mapper.CommunityPromptMapper;
import com.fuzstar.backend.prompt.model.CommunityPrompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Service
public class CommunityPromptService {

    private final CommunityPromptMapper promptMapper;
    private final ArtworkMapper artworkMapper;
    private final SensitiveWordSafetyAdapter safety;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;

    public CommunityPromptService(CommunityPromptMapper promptMapper,
                                  ArtworkMapper artworkMapper,
                                  SensitiveWordSafetyAdapter safety) {
        this.promptMapper = promptMapper;
        this.artworkMapper = artworkMapper;
        this.safety = safety;
    }

    public List<CommunityPrompt> list() {
        return promptMapper.selectList(new LambdaQueryWrapper<CommunityPrompt>()
                .eq(CommunityPrompt::getStatus, "PUBLISHED")
                .orderByDesc(CommunityPrompt::getCreatedAt));
    }

    public Map<String, Object> detail(String slug) {
        CommunityPrompt p = promptMapper.selectOne(new LambdaQueryWrapper<CommunityPrompt>()
                .eq(CommunityPrompt::getSlug, slug)
                .eq(CommunityPrompt::getStatus, "PUBLISHED"));
        if (p == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Prompt not found");
        }
        List<Artwork> entries = artworkMapper.selectList(new LambdaQueryWrapper<Artwork>()
                        .eq(Artwork::getVisibility, "PUBLIC")
                        .eq(Artwork::getModerationStatus, "APPROVED")
                        .eq(Artwork::getPublishStatus, "PUBLISHED")
                        .isNull(Artwork::getDeletedAt)
                        .orderByDesc(Artwork::getPublishedAt)
                        .last("LIMIT 100"))
                .stream()
                .filter(a -> a.getTags() != null && a.getTags().stream().anyMatch(t -> t.equalsIgnoreCase(p.getTag())))
                .toList();
        return Map.of("prompt", p, "artworks", entries);
    }

    public CommunityPrompt create(Long creatorId, String rawSlug, String title, String descriptionMarkdown,
                                  String rawTag, Long coverMediaId, OffsetDateTime startAt,
                                  OffsetDateTime endAt, String rawStatus) {
        String slug = rawSlug.trim().toLowerCase();
        if (!slug.matches("^[a-z0-9][a-z0-9-]{1,62}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid prompt slug");
        }
        if (promptMapper.selectCount(new LambdaQueryWrapper<CommunityPrompt>()
                .eq(CommunityPrompt::getSlug, slug)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "Prompt slug already exists");
        }
        String status = rawStatus == null ? "PUBLISHED" : rawStatus.trim().toUpperCase();
        if (!List.of("DRAFT", "PUBLISHED", "ARCHIVED").contains(status)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid prompt status");
        }
        if (startAt != null && endAt != null && !endAt.isAfter(startAt)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "endAt must be after startAt");
        }
        String tag = rawTag.trim().toLowerCase();
        if (tag.startsWith("#")) {
            tag = tag.substring(1).trim();
        }
        if (!tag.matches("^[\\p{L}\\p{N}_-]{1,32}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid prompt tag");
        }
        if (coverMediaId != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(creatorId, coverMediaId);
        }
        CommunityPrompt p = new CommunityPrompt();
        p.setSlug(slug);
        p.setTitle(safety.sanitizePlainText(title));
        p.setDescriptionMarkdown(safety.sanitizeMarkdownText(descriptionMarkdown));
        p.setTag(tag);
        p.setCoverMediaId(coverMediaId);
        p.setStartAt(startAt);
        p.setEndAt(endAt);
        p.setStatus(status);
        p.setCreatedBy(creatorId);
        OffsetDateTime now = OffsetDateTime.now();
        p.setCreatedAt(now);
        p.setUpdatedAt(now);
        promptMapper.insert(p);
        return p;
    }
}
