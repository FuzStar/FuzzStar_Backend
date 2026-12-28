package com.fuzstar.backend.world.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import com.fuzstar.backend.social.service.NotificationService;
import com.fuzstar.backend.world.mapper.WorldFursonaMapper;
import com.fuzstar.backend.world.mapper.WorldMapper;
import com.fuzstar.backend.world.model.World;
import com.fuzstar.backend.world.model.WorldFursona;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Service
public class WorldService {

    private final WorldMapper worldMapper;
    private final WorldFursonaMapper worldFursonaMapper;
    private final FursonaMapper fursonaMapper;
    private final AbacPolicyEngine abac;
    private final SensitiveWordSafetyAdapter safety;
    private final NotificationService notificationService;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;

    public WorldService(WorldMapper worldMapper,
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

    public World create(Long ownerId, String rawSlug, String name, String summary,
                        String loreMarkdown, String rulesMarkdown, Long coverMediaId, String rawVisibility) {
        String visibility = rawVisibility == null ? "PUBLIC" : rawVisibility;
        if (!List.of("PUBLIC", "FOLLOWERS_ONLY", "PRIVATE").contains(visibility)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid world visibility");
        }
        if (coverMediaId != null && mediaOwnershipGuard != null) {
            mediaOwnershipGuard.assertOwned(ownerId, coverMediaId);
        }
        String slug = rawSlug.trim().toLowerCase();
        if (!slug.matches("^[a-z0-9][a-z0-9-]{1,62}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid world slug");
        }
        if (worldMapper.selectCount(new LambdaQueryWrapper<World>()
                .eq(World::getSlug, slug)
                .isNull(World::getDeletedAt)) > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "World slug already exists");
        }
        World w = new World();
        w.setOwnerUserId(ownerId);
        w.setSlug(slug);
        w.setName(safety.sanitizePlainText(name));
        w.setSummary(safety.sanitizePlainText(summary));
        w.setLoreMarkdown(safety.sanitizeMarkdownText(loreMarkdown));
        w.setRulesMarkdown(safety.sanitizeMarkdownText(rulesMarkdown));
        w.setCoverMediaId(coverMediaId);
        w.setVisibility(visibility);
        OffsetDateTime now = OffsetDateTime.now();
        w.setCreatedAt(now);
        w.setUpdatedAt(now);
        worldMapper.insert(w);
        return w;
    }

    public List<World> list(Long ownerUserId) {
        return worldMapper.selectList(new LambdaQueryWrapper<World>()
                .eq(World::getVisibility, "PUBLIC")
                .isNull(World::getDeletedAt)
                .eq(ownerUserId != null, World::getOwnerUserId, ownerUserId)
                .orderByDesc(World::getCreatedAt)
                .last("LIMIT 50"));
    }

    public Map<String, Object> detail(String slug, Long viewerId, String role) {
        World w = worldMapper.selectOne(new LambdaQueryWrapper<World>()
                .eq(World::getSlug, slug).isNull(World::getDeletedAt));
        if (w == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "World not found");
        }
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
        return Map.of("world", w, "members", visibleMembers);
    }

    public WorldFursona addFursona(Long worldId, Long actorId, String actorRole, Long fursonaId, String roleTitle) {
        World w = worldMapper.selectById(worldId);
        if (w == null || w.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "World not found");
        }
        if (!w.getOwnerUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not owner of this world");
        }
        Fursona f = fursonaMapper.selectById(fursonaId);
        if (f == null || f.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        if ("PRIVATE".equals(f.getVisibility()) || "FOLLOWERS_ONLY".equals(f.getVisibility())) {
            abac.assertCanView(actorId, actorRole, f.getOwnerUserId(), f.getVisibility(), "APPROVED");
        }
        abac.assertNotBlocked(actorId, f.getOwnerUserId());
        WorldFursona existing = worldFursonaMapper.selectOne(new LambdaQueryWrapper<WorldFursona>()
                .eq(WorldFursona::getWorldId, worldId)
                .eq(WorldFursona::getFursonaId, f.getId()));
        if (existing != null) {
            return existing;
        }
        String status = f.getOwnerUserId().equals(actorId) ? "APPROVED" : "PENDING";
        WorldFursona wf = new WorldFursona();
        wf.setWorldId(worldId);
        wf.setFursonaId(f.getId());
        wf.setRoleTitle(safety.sanitizePlainText(roleTitle));
        wf.setStatus(status);
        wf.setAddedBy(actorId);
        wf.setCreatedAt(OffsetDateTime.now());
        worldFursonaMapper.insert(wf);

        if ("PENDING".equals(status)) {
            notificationService.notifyUser(f.getOwnerUserId(), actorId,
                    "WORLD_INVITE", "WORLD_FURSONA", wf.getId(),
                    Map.of("worldName", w.getName(), "fursonaName", f.getName()));
        }
        return wf;
    }

    public WorldFursona reviewMember(Long memberId, Long actorId, boolean approve) {
        WorldFursona wf = worldFursonaMapper.selectById(memberId);
        if (wf == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "World member request not found");
        }
        if (!"PENDING".equals(wf.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "World member invite already reviewed");
        }
        Fursona f = fursonaMapper.selectById(wf.getFursonaId());
        if (f == null || !f.getOwnerUserId().equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only fursona owner can review");
        }
        wf.setStatus(approve ? "APPROVED" : "REJECTED");
        worldFursonaMapper.updateById(wf);
        return wf;
    }
}
