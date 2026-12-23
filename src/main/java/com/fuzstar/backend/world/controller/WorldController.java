package com.fuzstar.backend.world.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.feature.RequireFeature;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.service.NotificationService;
import com.fuzstar.backend.world.mapper.WorldFursonaMapper;
import com.fuzstar.backend.world.mapper.WorldMapper;
import com.fuzstar.backend.world.model.World;
import com.fuzstar.backend.world.model.WorldFursona;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/worlds")
@Tag(name = "Worlds (Lore Universes)")
public class WorldController {

    private final WorldMapper worldMapper;
    private final WorldFursonaMapper worldFursonaMapper;
    private final FursonaMapper fursonaMapper;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;
    private final NotificationService notificationService;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;

    public WorldController(WorldMapper worldMapper,
                           WorldFursonaMapper worldFursonaMapper,
                           FursonaMapper fursonaMapper,
                           AbacPolicyEngine abac,
                           SensitiveWordSafetyAdapter safety,
                           NotificationService notificationService) {
        this.worldMapper = worldMapper;
        this.worldFursonaMapper = worldFursonaMapper;
        this.fursonaMapper = fursonaMapper;
        this.abac = abac;
        this.safety = safety;
        this.notificationService = notificationService;
    }

    @PostMapping
    @RequireFeature(configKey = "feature.worlds.enabled", blockWhenMuted = true)
    @Operation(summary = "Create a lore world / universe")
    public ApiResponse<World> create(@Valid @RequestBody CreateWorldRequest req,
                                     @AuthenticationPrincipal AuthPrincipal principal) {
        String visibility = req.visibility() == null ? "PUBLIC" : req.visibility();
        if (!List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid world visibility");
        }
        if (req.coverMediaId() != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(principal.userId(), req.coverMediaId());
        }
        String slug = req.slug().trim().toLowerCase();
        if (!slug.matches("^[a-z0-9][a-z0-9-]{1,62}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid world slug");
        }
        if (worldMapper.selectCount(new LambdaQueryWrapper<World>()
                .eq(World::getSlug, slug)
                .isNull(World::getDeletedAt)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "World slug already exists");
        }
        World w = new World();
        w.setOwnerUserId(principal.userId());
        w.setSlug(slug);
        w.setName(safety.sanitizePlainText(req.name()));
        w.setSummary(safety.sanitizePlainText(req.summary()));
        w.setLoreMarkdown(safety.sanitizeMarkdownText(req.loreMarkdown()));
        w.setRulesMarkdown(safety.sanitizeMarkdownText(req.rulesMarkdown()));
        w.setCoverMediaId(req.coverMediaId());
        w.setVisibility(visibility);
        OffsetDateTime now = OffsetDateTime.now();
        w.setCreatedAt(now);
        w.setUpdatedAt(now);
        worldMapper.insert(w);
        return ApiResponse.ok(w);
    }

    @GetMapping
    @RequireFeature(configKey = "feature.worlds.enabled")
    public ApiResponse<List<World>> list(@RequestParam(required = false) Long ownerUserId) {
        return ApiResponse.ok(worldMapper.selectList(new LambdaQueryWrapper<World>()
                .eq(World::getVisibility, "PUBLIC")
                .isNull(World::getDeletedAt)
                .eq(ownerUserId != null, World::getOwnerUserId, ownerUserId)
                .orderByDesc(World::getCreatedAt)
                .last("LIMIT 50")));
    }

    @GetMapping("/{slug}")
    @RequireFeature(configKey = "feature.worlds.enabled")
    public ApiResponse<Map<String, Object>> detail(@PathVariable String slug,
                                                   @AuthenticationPrincipal AuthPrincipal principal) {
        World w = worldMapper.selectOne(new LambdaQueryWrapper<World>()
                .eq(World::getSlug, slug).isNull(World::getDeletedAt));
        if (w == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "World not found");
        }
        Long viewerId = principal == null ? null : principal.userId();
        String role = principal == null ? null : principal.role();
        abac.assertCanView(viewerId, role, w.getOwnerUserId(), w.getVisibility(), "APPROVED");
        List<WorldFursona> links = worldFursonaMapper.selectList(new LambdaQueryWrapper<WorldFursona>()
                .eq(WorldFursona::getWorldId, w.getId())
                .eq(WorldFursona::getStatus, "APPROVED")
                .last("LIMIT 200"));
        List<WorldFursona> visibleMembers = links.stream().filter(link -> {
            Fursona f = fursonaMapper.selectById(link.getFursonaId());
            return f != null && f.getDeletedAt() == null
                    && abac.canView(viewerId, role, f.getOwnerUserId(), f.getVisibility(), "APPROVED");
        }).toList();
        return ApiResponse.ok(Map.of("world", w, "members", visibleMembers));
    }

    @PostMapping("/{worldId}/fursonas")
    @RequireFeature(configKey = "feature.worlds.enabled", blockWhenMuted = true)
    public ApiResponse<WorldFursona> addFursona(@PathVariable Long worldId,
                                                @Valid @RequestBody AddFursonaRequest req,
                                                @AuthenticationPrincipal AuthPrincipal principal) {
        World w = worldMapper.selectById(worldId);
        if (w == null || w.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "World not found");
        }
        if (!w.getOwnerUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this world");
        }
        Fursona f = fursonaMapper.selectById(req.fursonaId());
        if (f == null || f.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        if ("PRIVATE".equals(f.getVisibility()) || "FOLLOWERS_ONLY".equals(f.getVisibility())) {
            abac.assertCanView(principal.userId(), principal.role(), f.getOwnerUserId(), f.getVisibility(), "APPROVED");
        }
        abac.assertNotBlocked(principal.userId(), f.getOwnerUserId());
        WorldFursona existing = worldFursonaMapper.selectOne(new LambdaQueryWrapper<WorldFursona>()
                .eq(WorldFursona::getWorldId, worldId)
                .eq(WorldFursona::getFursonaId, f.getId()));
        if (existing != null) {
            return ApiResponse.ok(existing);
        }
        String status = f.getOwnerUserId().equals(principal.userId()) ? "APPROVED" : "PENDING";
        WorldFursona wf = new WorldFursona();
        wf.setWorldId(worldId);
        wf.setFursonaId(f.getId());
        wf.setRoleTitle(safety.sanitizePlainText(req.roleTitle()));
        wf.setStatus(status);
        wf.setAddedBy(principal.userId());
        wf.setCreatedAt(OffsetDateTime.now());
        worldFursonaMapper.insert(wf);

        if ("PENDING".equals(status)) {
            notificationService.notifyUser(f.getOwnerUserId(), principal.userId(),
                    "WORLD_INVITE", "WORLD_FURSONA", wf.getId(),
                    Map.of("worldName", w.getName(), "fursonaName", f.getName()));
        }
        return ApiResponse.ok(wf);
    }

    @PostMapping("/members/{memberId}/review")
    public ApiResponse<WorldFursona> reviewMember(@PathVariable Long memberId,
                                                  @Valid @RequestBody ReviewRequest req,
                                                  @AuthenticationPrincipal AuthPrincipal principal) {
        WorldFursona wf = worldFursonaMapper.selectById(memberId);
        if (wf == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "World member request not found");
        }
        if (!"PENDING".equals(wf.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "World member invite already reviewed");
        }
        Fursona f = fursonaMapper.selectById(wf.getFursonaId());
        if (f == null || !f.getOwnerUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only fursona owner can review");
        }
        wf.setStatus(req.approve() ? "APPROVED" : "REJECTED");
        worldFursonaMapper.updateById(wf);
        return ApiResponse.ok(wf);
    }

    public record CreateWorldRequest(@NotBlank String slug, @NotBlank String name, String summary,
                                     String loreMarkdown, String rulesMarkdown, Long coverMediaId, String visibility) {}
    public record AddFursonaRequest(@NotNull Long fursonaId, String roleTitle) {}
    public record ReviewRequest(@NotNull Boolean approve) {}
}
