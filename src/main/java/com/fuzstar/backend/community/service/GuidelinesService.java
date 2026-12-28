package com.fuzstar.backend.community.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.community.mapper.CommunityGuidelineMapper;
import com.fuzstar.backend.community.mapper.GuidelineAckMapper;
import com.fuzstar.backend.community.model.CommunityGuideline;
import com.fuzstar.backend.community.model.GuidelineAck;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Map;

@Service
public class GuidelinesService {

    private final CommunityGuidelineMapper guidelineMapper;
    private final GuidelineAckMapper ackMapper;

    public GuidelinesService(CommunityGuidelineMapper guidelineMapper, GuidelineAckMapper ackMapper) {
        this.guidelineMapper = guidelineMapper;
        this.ackMapper = ackMapper;
    }

    public Map<String, Object> current(Long userId) {
        CommunityGuideline g = guidelineMapper.selectOne(new LambdaQueryWrapper<CommunityGuideline>()
                .eq(CommunityGuideline::getActive, true)
                .orderByDesc(CommunityGuideline::getCreatedAt)
                .last("LIMIT 1"));
        if (g == null) {
            return Map.of("version", "none", "acknowledged", true);
        }
        boolean acked = false;
        if (userId != null) {
            acked = ackMapper.selectCount(new LambdaQueryWrapper<GuidelineAck>()
                    .eq(GuidelineAck::getGuidelineVersion, g.getVersion())
                    .eq(GuidelineAck::getUserId, userId)) > 0;
        }
        return Map.of(
                "version", g.getVersion(),
                "title", g.getTitle(),
                "contentMarkdown", g.getContentMarkdown(),
                "acknowledged", acked
        );
    }

    public GuidelineAck ack(String version, Long userId) {
        CommunityGuideline target = guidelineMapper.selectOne(new LambdaQueryWrapper<CommunityGuideline>()
                .eq(CommunityGuideline::getVersion, version));
        if (target == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Guideline version not found");
        }
        GuidelineAck existing = ackMapper.selectOne(new LambdaQueryWrapper<GuidelineAck>()
                .eq(GuidelineAck::getGuidelineVersion, version)
                .eq(GuidelineAck::getUserId, userId));
        if (existing != null) {
            return existing;
        }
        GuidelineAck ack = new GuidelineAck();
        ack.setGuidelineVersion(version);
        ack.setUserId(userId);
        ack.setAckedAt(OffsetDateTime.now());
        ackMapper.insert(ack);
        return ack;
    }

    public CommunityGuideline publish(String version, String title, String contentMarkdown, Long creatorId) {
        String ver = version.trim();
        String cleanTitle = title.trim();
        if (ver.isEmpty() || cleanTitle.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "version and title are required");
        }
        Long dup = guidelineMapper.selectCount(new LambdaQueryWrapper<CommunityGuideline>()
                .eq(CommunityGuideline::getVersion, ver));
        if (dup != null && dup > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "Guideline version already exists: " + ver);
        }
        guidelineMapper.update(null, new LambdaUpdateWrapper<CommunityGuideline>()
                .eq(CommunityGuideline::getActive, true)
                .set(CommunityGuideline::getActive, false));
        CommunityGuideline g = new CommunityGuideline();
        g.setVersion(ver);
        g.setTitle(cleanTitle);
        g.setContentMarkdown(contentMarkdown == null ? "" : contentMarkdown);
        g.setActive(true);
        g.setCreatedBy(creatorId);
        g.setCreatedAt(OffsetDateTime.now());
        guidelineMapper.insert(g);
        return g;
    }
}
