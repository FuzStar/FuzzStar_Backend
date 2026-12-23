package com.fuzstar.backend.community.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.community.mapper.CommunityGuidelineMapper;
import com.fuzstar.backend.community.mapper.GuidelineAckMapper;
import com.fuzstar.backend.community.model.CommunityGuideline;
import com.fuzstar.backend.community.model.GuidelineAck;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.Map;

@RestController
@Tag(name = "Community Guidelines Versioning")
public class GuidelinesController {

    private final CommunityGuidelineMapper guidelineMapper;
    private final GuidelineAckMapper ackMapper;

    public GuidelinesController(CommunityGuidelineMapper guidelineMapper, GuidelineAckMapper ackMapper) {
        this.guidelineMapper = guidelineMapper;
        this.ackMapper = ackMapper;
    }

    @GetMapping("/api/v1/guidelines/current")
    public ApiResponse<Map<String, Object>> current(@AuthenticationPrincipal AuthPrincipal principal) {
        CommunityGuideline g = guidelineMapper.selectOne(new LambdaQueryWrapper<CommunityGuideline>()
                .eq(CommunityGuideline::getActive, true)
                .orderByDesc(CommunityGuideline::getCreatedAt)
                .last("LIMIT 1"));
        if (g == null) {
            return ApiResponse.ok(Map.of("version", "none", "acknowledged", true));
        }
        boolean acked = false;
        if (principal != null) {
            acked = ackMapper.selectCount(new LambdaQueryWrapper<GuidelineAck>()
                    .eq(GuidelineAck::getGuidelineVersion, g.getVersion())
                    .eq(GuidelineAck::getUserId, principal.userId())) > 0;
        }
        return ApiResponse.ok(Map.of(
                "version", g.getVersion(),
                "title", g.getTitle(),
                "contentMarkdown", g.getContentMarkdown(),
                "acknowledged", acked
        ));
    }

    @PostMapping("/api/v1/guidelines/{version}/ack")
    public ApiResponse<GuidelineAck> ack(@PathVariable String version,
                                         @AuthenticationPrincipal AuthPrincipal principal) {
        GuidelineAck existing = ackMapper.selectOne(new LambdaQueryWrapper<GuidelineAck>()
                .eq(GuidelineAck::getGuidelineVersion, version)
                .eq(GuidelineAck::getUserId, principal.userId()));
        if (existing != null) {
            return ApiResponse.ok(existing);
        }
        GuidelineAck ack = new GuidelineAck();
        ack.setGuidelineVersion(version);
        ack.setUserId(principal.userId());
        ack.setAckedAt(OffsetDateTime.now());
        ackMapper.insert(ack);
        return ApiResponse.ok(ack);
    }

    @PostMapping("/api/v1/admin/guidelines")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<CommunityGuideline> publish(@Valid @RequestBody PublishGuidelineRequest req,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        guidelineMapper.update(null, new LambdaUpdateWrapper<CommunityGuideline>()
                .eq(CommunityGuideline::getActive, true)
                .set(CommunityGuideline::getActive, false));
        CommunityGuideline g = new CommunityGuideline();
        g.setVersion(req.version().trim());
        g.setTitle(req.title().trim());
        g.setContentMarkdown(req.contentMarkdown() == null ? "" : req.contentMarkdown());
        g.setActive(true);
        g.setCreatedBy(principal.userId());
        g.setCreatedAt(OffsetDateTime.now());
        guidelineMapper.insert(g);
        return ApiResponse.ok(g);
    }

    public record PublishGuidelineRequest(@NotBlank String version, @NotBlank String title, String contentMarkdown) {}
}
