package com.fuzstar.backend.gallery.coauthor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.gallery.coauthor.mapper.ArtworkCollabCreditMapper;
import com.fuzstar.backend.gallery.coauthor.model.ArtworkCoauthor;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.identity.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class ArtworkCoauthorService {

    private final ArtworkCollabCreditMapper coauthorMapper;
    private final ArtworkMapper artworkMapper;
    private final UserMapper userMapper;
    private final DynamicConfigService configService;

    public ArtworkCoauthorService(ArtworkCollabCreditMapper coauthorMapper,
                                  ArtworkMapper artworkMapper,
                                  UserMapper userMapper,
                                  DynamicConfigService configService) {
        this.coauthorMapper = coauthorMapper;
        this.artworkMapper = artworkMapper;
        this.userMapper = userMapper;
        this.configService = configService;
    }

    @Transactional
    public ArtworkCoauthor invite(Long authorId, Long artworkId, Long coauthorUserId, String roleLabel) {
        requireEnabled();
        if (authorId.equals(coauthorUserId)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Cannot invite yourself as co-author");
        }
        Artwork art = artworkMapper.selectById(artworkId);
        if (art == null || art.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Artwork not found");
        }
        if (!authorId.equals(art.getAuthorUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the primary author can invite co-authors");
        }
        if (userMapper.selectById(coauthorUserId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Target user not found");
        }
        ArtworkCoauthor existing = coauthorMapper.selectOne(new LambdaQueryWrapper<ArtworkCoauthor>()
                .eq(ArtworkCoauthor::getArtworkId, artworkId)
                .eq(ArtworkCoauthor::getCoauthorUserId, coauthorUserId));
        if (existing != null) {
            return existing;
        }
        ArtworkCoauthor row = new ArtworkCoauthor();
        row.setArtworkId(artworkId);
        row.setAuthorUserId(authorId);
        row.setCoauthorUserId(coauthorUserId);
        row.setRoleLabel((roleLabel == null || roleLabel.isBlank()) ? "CO_AUTHOR" : roleLabel.trim().toUpperCase(Locale.ROOT));
        row.setStatus("PENDING");
        row.setCreatedAt(OffsetDateTime.now());
        coauthorMapper.insert(row);
        return row;
    }

    @Transactional
    public ArtworkCoauthor respond(Long coauthorUserId, Long inviteId, boolean accept) {
        requireEnabled();
        ArtworkCoauthor row = coauthorMapper.selectById(inviteId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Co-author invitation not found");
        }
        if (!coauthorUserId.equals(row.getCoauthorUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the invited co-author can respond");
        }
        row.setStatus(accept ? "ACCEPTED" : "REJECTED");
        row.setRespondedAt(OffsetDateTime.now());
        coauthorMapper.updateById(row);
        return row;
    }

    public List<ArtworkCoauthor> listConfirmed(Long artworkId) {
        return coauthorMapper.selectList(new LambdaQueryWrapper<ArtworkCoauthor>()
                .eq(ArtworkCoauthor::getArtworkId, artworkId)
                .eq(ArtworkCoauthor::getStatus, "ACCEPTED")
                .orderByAsc(ArtworkCoauthor::getCreatedAt)
                .last("LIMIT 50"));
    }

    private void requireEnabled() {
        if (!configService.getBoolean("feature.artwork_coauthors.enabled", true)) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Artwork co-authors feature is disabled");
        }
    }
}
