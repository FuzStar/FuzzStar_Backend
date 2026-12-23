package com.fuzstar.backend.ecosystem.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.ecosystem.mapper.*;
import com.fuzstar.backend.ecosystem.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.image.BufferedImage;
import java.time.OffsetDateTime;
import java.util.*;

@Service
public class ColorPaletteAndCareService {

    private final FursonaColorPaletteMapper paletteMapper;
    private final FursuitCareLogMapper careLogMapper;
    private final ConventionChecklistMapper checklistMapper;
    private final ConventionChecklistItemMapper checklistItemMapper;
    private final DynamicConfigService configService;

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
        int maxColors = Math.max(1, configService.getInt("palette.max_colors"));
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
        FursonaColorPalette p = new FursonaColorPalette();
        p.setFursonaId(fursonaId);
        p.setName(name.trim());
        p.setHexColors(normalized);
        p.setSourceMediaId(sourceMediaId);
        p.setCreatedBy(userId);
        p.setCreatedAt(OffsetDateTime.now());
        paletteMapper.insert(p);
        return p;
    }

    public List<FursonaColorPalette> listPalettes(Long fursonaId) {
        return paletteMapper.selectList(new LambdaQueryWrapper<FursonaColorPalette>()
                .eq(FursonaColorPalette::getFursonaId, fursonaId)
                .orderByDesc(FursonaColorPalette::getCreatedAt));
    }

    @Transactional
    public FursuitCareLog addCareLog(Long fursuitId, String careType, String notes,
                                     String storageSpec, OffsetDateTime performedAt,
                                     OffsetDateTime nextDueAt, Long userId) {
        FursuitCareLog log = new FursuitCareLog();
        log.setFursuitId(fursuitId);
        log.setCareType(careType.trim().toUpperCase(Locale.ROOT));
        log.setNotes(notes == null ? "" : notes.trim());
        log.setStorageSpec(storageSpec == null ? "" : storageSpec.trim());
        log.setPerformedAt(performedAt == null ? OffsetDateTime.now() : performedAt);
        log.setNextDueAt(nextDueAt);
        log.setCreatedBy(userId);
        log.setCreatedAt(OffsetDateTime.now());
        careLogMapper.insert(log);
        return log;
    }

    public List<FursuitCareLog> listCareLogs(Long fursuitId) {
        return careLogMapper.selectList(new LambdaQueryWrapper<FursuitCareLog>()
                .eq(FursuitCareLog::getFursuitId, fursuitId)
                .orderByDesc(FursuitCareLog::getPerformedAt));
    }

    public List<FursuitCareLog> listDueReminders(Long fursuitId, OffsetDateTime until) {
        return careLogMapper.selectList(new LambdaQueryWrapper<FursuitCareLog>()
                .eq(FursuitCareLog::getFursuitId, fursuitId)
                .isNotNull(FursuitCareLog::getNextDueAt)
                .le(FursuitCareLog::getNextDueAt, until)
                .orderByAsc(FursuitCareLog::getNextDueAt));
    }

    @Transactional
    public ConventionChecklist createChecklist(Long conventionId, Long userId, String title, boolean isTemplate) {
        ConventionChecklist list = new ConventionChecklist();
        list.setConventionId(conventionId);
        list.setUserId(userId);
        list.setTitle(title.trim());
        list.setIsTemplate(isTemplate);
        list.setCreatedAt(OffsetDateTime.now());
        checklistMapper.insert(list);
        return list;
    }

    @Transactional
    public ConventionChecklistItem addChecklistItem(Long checklistId, String label, String category, int sortOrder) {
        ConventionChecklistItem item = new ConventionChecklistItem();
        item.setChecklistId(checklistId);
        item.setLabel(label.trim());
        item.setCategory(category == null || category.isBlank() ? "GENERAL" : category.trim().toUpperCase(Locale.ROOT));
        item.setChecked(false);
        item.setSortOrder(sortOrder);
        checklistItemMapper.insert(item);
        return item;
    }

    @Transactional
    public ConventionChecklistItem toggleChecklistItem(Long itemId, boolean checked) {
        ConventionChecklistItem item = checklistItemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Checklist item not found");
        }
        item.setChecked(checked);
        checklistItemMapper.updateById(item);
        return item;
    }

    public Map<String, Object> getChecklistProgress(Long checklistId) {
        List<ConventionChecklistItem> items = checklistItemMapper.selectList(
                new LambdaQueryWrapper<ConventionChecklistItem>()
                        .eq(ConventionChecklistItem::getChecklistId, checklistId)
                        .orderByAsc(ConventionChecklistItem::getSortOrder));
        long done = items.stream().filter(i -> Boolean.TRUE.equals(i.getChecked())).count();
        return Map.of("checklistId", checklistId, "total", items.size(), "completed", done, "items", items);
    }
}
