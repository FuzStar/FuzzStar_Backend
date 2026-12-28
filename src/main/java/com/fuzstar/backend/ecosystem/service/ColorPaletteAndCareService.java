package com.fuzstar.backend.ecosystem.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.ecosystem.mapper.*;
import com.fuzstar.backend.ecosystem.model.*;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.mapper.FursuitMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.model.Fursuit;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.mapper.UserPrivacySettingMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import com.fuzstar.backend.media.service.MediaOwnershipGuard;
import com.fuzstar.backend.moderation.service.ContentSafetyGateway;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import com.fuzstar.backend.security.abac.AbacPolicyEngine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.image.BufferedImage;
import java.time.OffsetDateTime;
import java.util.*;

@Service
public class ColorPaletteAndCareService {

    private static final Set<String> CARE_TYPES = Set.of("WASH", "BRUSH", "FAN_CHECK", "REPAIR", "STORAGE");
    private static final Set<String> CHECKLIST_CATEGORIES = Set.of("GENERAL", "FURSUIT", "PHOTO", "DOCS");
    private static final Set<String> PRIVILEGED_ROLES = Set.of("ADMIN", "MODERATOR");

    private final FursonaColorPaletteMapper paletteMapper;
    private final FursuitCareLogMapper careLogMapper;
    private final ConventionChecklistMapper checklistMapper;
    private final ConventionChecklistItemMapper checklistItemMapper;
    private final DynamicConfigService configService;

    @Autowired(required = false)
    private FursonaMapper fursonaMapper;
    @Autowired(required = false)
    private FursuitMapper fursuitMapper;
    @Autowired(required = false)
    private MediaOwnershipGuard mediaOwnershipGuard;
    @Autowired(required = false)
    private AbacPolicyEngine abac;
    @Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;
    @Autowired(required = false)
    private UserMapper userMapper;
    @Autowired(required = false)
    private UserPrivacySettingMapper privacyMapper;

    public ColorPaletteAndCareService(FursonaColorPaletteMapper paletteMapper,
                                      FursuitCareLogMapper careLogMapper,
                                      ConventionChecklistMapper checklistMapper,
                                      ConventionChecklistItemMapper checklistItemMapper,
                                      DynamicConfigService configService) {
        this.paletteMapper = paletteMapper;
        this.careLogMapper = careLogMapper;
        this.checklistMapper = checklistMapper;
        this.checklistItemMapper = checklistItemMapper;
        this.configService = configService;
    }

    /**
     * Pure-Java quantized color histogram extractor for ref-sheet color palettes.
     */
    public static List<String> extractHexPalette(BufferedImage image, int maxColors) {
        if (image == null || maxColors <= 0) {
            return List.of();
        }
        Map<Integer, Integer> histogram = new HashMap<>();
        int stepX = Math.max(1, image.getWidth() / 64);
        int stepY = Math.max(1, image.getHeight() / 64);
        for (int y = 0; y < image.getHeight(); y += stepY) {
            for (int x = 0; x < image.getWidth(); x += stepX) {
                int rgb = image.getRGB(x, y);
                int r = ((rgb >> 16) & 0xFF) & 0xF0;
                int g = ((rgb >> 8) & 0xFF) & 0xF0;
                int b = (rgb & 0xFF) & 0xF0;
                int quantized = (r << 16) | (g << 8) | b;
                histogram.merge(quantized, 1, Integer::sum);
            }
        }
        return histogram.entrySet().stream()
                .sorted(Map.Entry.<Integer, Integer>comparingByValue().reversed())
                .limit(maxColors)
                .map(e -> String.format("#%06X", e.getKey()))
                .toList();
    }

    @Transactional
    public FursonaColorPalette savePalette(Long fursonaId, String name, List<String> hexColors,
                                           Long sourceMediaId, Long userId) {
        if (fursonaId == null || fursonaId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "fursonaId is required");
        }
        if (fursonaMapper != null) {
            Fursona fursona = fursonaMapper.selectById(fursonaId);
            if (fursona == null || fursona.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
            }
            if (!Objects.equals(fursona.getOwnerUserId(), userId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Only the fursona owner can save palettes");
            }
        }
        if (mediaOwnershipGuard != null) {
            if (sourceMediaId != null && userId == null) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Unable to verify media ownership");
            }
            mediaOwnershipGuard.assertOwned(userId, sourceMediaId);
        }
        String cleanName = cleanText(name, 100, "name", false);
        int maxColors = Math.min(20, Math.max(1, configService.getInt("palette.max_colors")));
        if (hexColors == null || hexColors.isEmpty() || hexColors.size() > maxColors) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Palette must contain 1 to " + maxColors + " colors");
        }
        List<String> normalized = new ArrayList<>();
        for (String c : hexColors) {
            String trimmed = c == null ? "" : c.trim().toUpperCase(Locale.ROOT);
            if (!trimmed.matches("^#[0-9A-F]{6}$")) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid hex color: " + c);
            }
            normalized.add(trimmed);
        }
        assertSafe(cleanName);
        FursonaColorPalette p = new FursonaColorPalette();
        p.setFursonaId(fursonaId);
        p.setName(cleanName);
        p.setHexColors(normalized);
        p.setSourceMediaId(sourceMediaId);
        p.setCreatedBy(userId);
        p.setCreatedAt(OffsetDateTime.now());
        paletteMapper.insert(p);
        return p;
    }

    public List<FursonaColorPalette> listPalettes(Long fursonaId) {
        return listPalettes(fursonaId, null, null);
    }

    public List<FursonaColorPalette> listPalettes(Long fursonaId, Long viewerId, String viewerRole) {
        assertFursonaVisible(fursonaId, viewerId, viewerRole);
        return paletteMapper.selectList(new LambdaQueryWrapper<FursonaColorPalette>()
                .eq(FursonaColorPalette::getFursonaId, fursonaId)
                .orderByDesc(FursonaColorPalette::getCreatedAt)
                .last("LIMIT 100"));
    }

    @Transactional
    public FursuitCareLog addCareLog(Long fursuitId, String careType, String notes,
                                     String storageSpec, OffsetDateTime performedAt,
                                     OffsetDateTime nextDueAt, Long userId) {
        if (fursuitId == null || fursuitId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "fursuitId is required");
        }
        if (fursuitMapper != null) {
            Fursuit fursuit = fursuitMapper.selectById(fursuitId);
            if (fursuit == null || fursuit.getDeletedAt() != null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
            }
            if (!Objects.equals(fursuit.getOwnerUserId(), userId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Only the fursuit owner can add care logs");
            }
        }
        String type = cleanText(careType, 32, "careType", false).toUpperCase(Locale.ROOT);
        if (!CARE_TYPES.contains(type)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported careType");
        }
        String cleanNotes = cleanText(notes, 2000, "notes", true);
        String cleanStorage = cleanText(storageSpec, 200, "storageSpec", true);
        assertSafe(cleanNotes + " " + cleanStorage);
        OffsetDateTime performed = performedAt == null ? OffsetDateTime.now() : performedAt;
        if (performed.isAfter(OffsetDateTime.now().plusMinutes(5))) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "performedAt cannot be in the future");
        }
        if (nextDueAt != null && nextDueAt.isBefore(performed)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "nextDueAt must be after performedAt");
        }
        FursuitCareLog log = new FursuitCareLog();
        log.setFursuitId(fursuitId);
        log.setCareType(type);
        log.setNotes(cleanNotes);
        log.setStorageSpec(cleanStorage);
        log.setPerformedAt(performed);
        log.setNextDueAt(nextDueAt);
        log.setCreatedBy(userId);
        log.setCreatedAt(OffsetDateTime.now());
        careLogMapper.insert(log);
        return log;
    }

    public List<FursuitCareLog> listCareLogs(Long fursuitId) {
        return listCareLogs(fursuitId, null, null);
    }

    public List<FursuitCareLog> listCareLogs(Long fursuitId, Long viewerId, String viewerRole) {
        assertFursuitVisible(fursuitId, viewerId, viewerRole);
        return careLogMapper.selectList(new LambdaQueryWrapper<FursuitCareLog>()
                .eq(FursuitCareLog::getFursuitId, fursuitId)
                .orderByDesc(FursuitCareLog::getPerformedAt)
                .last("LIMIT 200"));
    }

    public List<FursuitCareLog> listDueReminders(Long fursuitId, OffsetDateTime until) {
        return listDueReminders(fursuitId, until, null, null);
    }

    public List<FursuitCareLog> listDueReminders(Long fursuitId, OffsetDateTime until, Long viewerId, String viewerRole) {
        assertFursuitVisible(fursuitId, viewerId, viewerRole);
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime effectiveUntil = until == null ? now.plusDays(30) : until;
        if (effectiveUntil.isAfter(now.plusDays(365))) {
            effectiveUntil = now.plusDays(365);
        }
        return careLogMapper.selectList(new LambdaQueryWrapper<FursuitCareLog>()
                .eq(FursuitCareLog::getFursuitId, fursuitId)
                .isNotNull(FursuitCareLog::getNextDueAt)
                .le(FursuitCareLog::getNextDueAt, effectiveUntil)
                .orderByAsc(FursuitCareLog::getNextDueAt)
                .last("LIMIT 200"));
    }

    @Transactional
    public ConventionChecklist createChecklist(Long conventionId, Long userId, String title, boolean isTemplate) {
        if (conventionId != null && conventionId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid conventionId");
        }
        String cleanTitle = cleanText(title, 140, "title", false);
        assertSafe(cleanTitle);
        ConventionChecklist list = new ConventionChecklist();
        list.setConventionId(conventionId);
        list.setUserId(userId);
        list.setTitle(cleanTitle);
        list.setIsTemplate(isTemplate);
        list.setCreatedAt(OffsetDateTime.now());
        checklistMapper.insert(list);
        return list;
    }

    @Transactional
    public ConventionChecklistItem addChecklistItem(Long checklistId, Long userId, String userRole,
                                                    String label, String category, int sortOrder) {
        ConventionChecklist checklist = requireOwnedChecklist(checklistId, userId, userRole);
        String cleanLabel = cleanText(label, 160, "label", false);
        String cleanCategory = category == null || category.isBlank()
                ? "GENERAL" : category.trim().toUpperCase(Locale.ROOT);
        if (!CHECKLIST_CATEGORIES.contains(cleanCategory)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported checklist item category");
        }
        if (sortOrder < -10000 || sortOrder > 10000) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "sortOrder out of range");
        }
        assertSafe(cleanLabel);
        ConventionChecklistItem item = new ConventionChecklistItem();
        item.setChecklistId(checklistId);
        item.setLabel(cleanLabel);
        item.setCategory(cleanCategory);
        item.setChecked(false);
        item.setSortOrder(sortOrder);
        checklistItemMapper.insert(item);
        return item;
    }

    @Transactional
    public ConventionChecklistItem toggleChecklistItem(Long itemId, Long userId, String userRole, boolean checked) {
        ConventionChecklistItem item = checklistItemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Checklist item not found");
        }
        requireOwnedChecklist(item.getChecklistId(), userId, userRole);
        item.setChecked(checked);
        checklistItemMapper.updateById(item);
        return item;
    }

    public Map<String, Object> getChecklistProgress(Long checklistId, Long userId, String userRole) {
        requireOwnedChecklist(checklistId, userId, userRole);
        List<ConventionChecklistItem> items = checklistItemMapper.selectList(
                new LambdaQueryWrapper<ConventionChecklistItem>()
                        .eq(ConventionChecklistItem::getChecklistId, checklistId)
                        .orderByAsc(ConventionChecklistItem::getSortOrder)
                        .last("LIMIT 500"));
        long done = items.stream().filter(i -> Boolean.TRUE.equals(i.getChecked())).count();
        return Map.of("checklistId", checklistId, "total", items.size(), "completed", done, "items", items);
    }

    private ConventionChecklist requireOwnedChecklist(Long checklistId, Long userId, String userRole) {
        ConventionChecklist checklist = checklistId == null ? null : checklistMapper.selectById(checklistId);
        if (checklist == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Checklist not found");
        }
        boolean privileged = userRole != null && PRIVILEGED_ROLES.contains(userRole.toUpperCase(Locale.ROOT));
        if (!privileged && (userId == null || !Objects.equals(checklist.getUserId(), userId))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the checklist owner can access this checklist");
        }
        return checklist;
    }

    private void assertFursonaVisible(Long fursonaId, Long viewerId, String viewerRole) {
        if (fursonaMapper == null) {
            return;
        }
        Fursona fursona = fursonaId == null ? null : fursonaMapper.selectById(fursonaId);
        if (fursona == null || fursona.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        assertOwnerProfileVisible(fursona.getOwnerUserId(), viewerId, viewerRole);
        if (abac != null) {
            abac.assertCanView(viewerId, viewerRole, fursona.getOwnerUserId(), fursona.getVisibility(), "APPROVED");
        } else {
            boolean privileged = viewerRole != null && PRIVILEGED_ROLES.contains(viewerRole.toUpperCase(Locale.ROOT));
            boolean owner = viewerId != null && Objects.equals(viewerId, fursona.getOwnerUserId());
            if (!privileged && !owner && !"PUBLIC".equalsIgnoreCase(fursona.getVisibility())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to view this fursona");
            }
        }
    }

    private void assertFursuitVisible(Long fursuitId, Long viewerId, String viewerRole) {
        if (fursuitMapper == null) {
            return;
        }
        Fursuit fursuit = fursuitId == null ? null : fursuitMapper.selectById(fursuitId);
        if (fursuit == null || fursuit.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursuit not found");
        }
        assertOwnerProfileVisible(fursuit.getOwnerUserId(), viewerId, viewerRole);
        if (abac != null) {
            abac.assertCanView(viewerId, viewerRole, fursuit.getOwnerUserId(), fursuit.getVisibility(), "APPROVED");
        } else {
            boolean privileged = viewerRole != null && PRIVILEGED_ROLES.contains(viewerRole.toUpperCase(Locale.ROOT));
            boolean owner = viewerId != null && Objects.equals(viewerId, fursuit.getOwnerUserId());
            if (!privileged && !owner && !"PUBLIC".equalsIgnoreCase(fursuit.getVisibility())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to view this fursuit");
            }
        }
    }

    private void assertOwnerProfileVisible(Long ownerUserId, Long viewerId, String viewerRole) {
        if (ownerUserId == null) {
            return;
        }
        boolean privileged = viewerRole != null && PRIVILEGED_ROLES.contains(viewerRole.toUpperCase(Locale.ROOT));
        boolean isOwner = viewerId != null && Objects.equals(viewerId, ownerUserId);
        if (userMapper != null) {
            User owner = userMapper.selectById(ownerUserId);
            if (owner == null || owner.getDeletedAt() != null
                    || "DELETED".equals(owner.getStatus()) || "PENDING_DELETION".equals(owner.getStatus())) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "Owner not found");
            }
        }
        if (!privileged && !isOwner && privacyMapper != null) {
            UserPrivacySetting privacy = privacyMapper.selectById(ownerUserId);
            String profileVisibility = (privacy != null && privacy.getProfileVisibility() != null)
                    ? privacy.getProfileVisibility() : "PUBLIC";
            if (!"PUBLIC".equalsIgnoreCase(profileVisibility)) {
                if (abac != null) {
                    abac.assertCanView(viewerId, viewerRole, ownerUserId, profileVisibility, "APPROVED");
                } else {
                    throw new BusinessException(ErrorCode.FORBIDDEN, "Owner profile is restricted");
                }
            }
        }
    }

    private String cleanText(String input, int maxLength, String field, boolean allowEmpty) {
        String raw = input == null ? "" : input;
        String cleaned = safety != null ? safety.sanitizePlainText(raw) : raw;
        cleaned = cleaned.trim();
        if (!allowEmpty && cleaned.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " is required");
        }
        if (cleaned.length() > maxLength) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " exceeds maximum length");
        }
        return cleaned;
    }

    private void assertSafe(String text) {
        if (text == null || text.isBlank() || safety == null) {
            return;
        }
        ContentSafetyGateway.SafetyCheckResult check = safety.checkText(text);
        if (check != null && check.decision() == ContentSafetyGateway.Decision.BLOCK) {
            throw new BusinessException(ErrorCode.CONTENT_BLOCKED, check.reason());
        }
    }
}