package com.fuzstar.backend.creator.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.creator.mapper.CreatorCommissionBoardMapper;
import com.fuzstar.backend.creator.mapper.CreatorQueueSlotMapper;
import com.fuzstar.backend.creator.model.CreatorCommissionBoard;
import com.fuzstar.backend.creator.model.CreatorQueueSlot;
import com.fuzstar.backend.creator.schedule.mapper.CreatorCommissionProfileMapper;
import com.fuzstar.backend.creator.schedule.model.CreatorCommissionProfile;
import com.fuzstar.backend.moderation.service.SensitiveWordSafetyAdapter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.*;

@Service
public class CommissionBoardService {
    private static final Set<String> VALID_STATUS = Set.of("OPEN", "WAITLIST", "CLOSED");
    private static final Set<String> VALID_STAGES = Set.of("QUEUED", "SKETCH", "LINEART", "COLORING", "COMPLETED");

    private final CreatorCommissionBoardMapper boardMapper;
    private final CreatorQueueSlotMapper slotMapper;
    private final DynamicConfigService configService;
    @Autowired(required = false)
    private SensitiveWordSafetyAdapter safety;
    @Autowired(required = false)
    private CreatorCommissionProfileMapper v34ProfileMapper;

    public CommissionBoardService(CreatorCommissionBoardMapper boardMapper,
                                  CreatorQueueSlotMapper slotMapper,
                                  DynamicConfigService configService) {
        this.boardMapper = boardMapper;
        this.slotMapper = slotMapper;
        this.configService = configService;
    }

    @Transactional
    public CreatorCommissionBoard upsertBoard(Long userId, String status, String headline,
                                              String turnaroundNote, String externalQueueUrl,
                                              String rulesMarkdown) {
        assertEnabled();
        String normStatus = status == null ? "CLOSED" : status.trim().toUpperCase(Locale.ROOT);
        if (!VALID_STATUS.contains(normStatus)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported board status: " + normStatus);
        }
        String url = externalQueueUrl == null ? "" : externalQueueUrl.trim();
        if (!url.isEmpty()) {
            validateHttpsUrl(url);
        }
        CreatorCommissionBoard existing = boardMapper.selectById(userId);
        CreatorCommissionBoard row = existing == null ? new CreatorCommissionBoard() : existing;
        row.setUserId(userId);
        row.setStatus(normStatus);
        row.setHeadline(cleanPlain(headline, 160));
        row.setTurnaroundNote(cleanPlain(turnaroundNote, 200));
        row.setExternalQueueUrl(url);
        row.setRulesMarkdown(cleanMarkdown(rulesMarkdown, 5000));
        row.setUpdatedAt(OffsetDateTime.now());
        if (existing == null) boardMapper.insert(row); else boardMapper.updateById(row);
        if (v34ProfileMapper != null) {
            CreatorCommissionProfile p = v34ProfileMapper.selectById(userId);
            OffsetDateTime now = row.getUpdatedAt();
            if (p == null) {
                p = new CreatorCommissionProfile();
                p.setUserId(userId);
                p.setRoleType("ARTIST");
                p.setCurrencyHint("CNY");
                p.setTermsUrl("");
                p.setExternalLinksJson(url.isEmpty() ? "[]" : "[\"" + url.replace("\"", "") + "\"]");
                p.setStatusLight(normStatus);
                p.setNote(row.getHeadline());
                p.setUpdatedAt(now);
                v34ProfileMapper.insert(p);
            } else {
                p.setStatusLight(normStatus);
                p.setNote(row.getHeadline());
                p.setUpdatedAt(now);
                v34ProfileMapper.updateById(p);
            }
        }
        return row;
    }

    @Transactional
    public CreatorQueueSlot addSlot(Long creatorUserId, String slotLabel, String stage, int sortOrder, String note) {
        assertEnabled();
        String label = cleanPlain(slotLabel, 120);
        if (label.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "slotLabel is required");
        }
        String normStage = stage == null ? "QUEUED" : stage.trim().toUpperCase(Locale.ROOT);
        if (!VALID_STAGES.contains(normStage)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported queue stage: " + normStage);
        }
        CreatorQueueSlot slot = new CreatorQueueSlot();
        slot.setCreatorUserId(creatorUserId);
        slot.setSlotLabel(label);
        slot.setStage(normStage);
        slot.setSortOrder(sortOrder);
        slot.setNote(cleanPlain(note, 300));
        slot.setUpdatedAt(OffsetDateTime.now());
        slotMapper.insert(slot);
        return slot;
    }

    @Transactional
    public CreatorQueueSlot updateSlotStage(Long creatorUserId, Long slotId, String stage, String note) {
        assertEnabled();
        CreatorQueueSlot slot = slotMapper.selectById(slotId);
        if (slot == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Queue slot not found");
        }
        if (!creatorUserId.equals(slot.getCreatorUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the creator can update this queue slot");
        }
        String normStage = stage == null ? "" : stage.trim().toUpperCase(Locale.ROOT);
        if (!VALID_STAGES.contains(normStage)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported queue stage: " + normStage);
        }
        slot.setStage(normStage);
        if (note != null) {
            slot.setNote(cleanPlain(note, 300));
        }
        slot.setUpdatedAt(OffsetDateTime.now());
        slotMapper.updateById(slot);
        return slot;
    }

    @Transactional
    public void deleteSlot(Long creatorUserId, Long slotId) {
        assertEnabled();
        CreatorQueueSlot slot = slotMapper.selectById(slotId);
        if (slot == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Queue slot not found");
        }
        if (!creatorUserId.equals(slot.getCreatorUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the creator can delete this queue slot");
        }
        slotMapper.deleteById(slotId);
    }

    public Map<String, Object> getPublicBoard(Long userId) {
        assertEnabled();
        CreatorCommissionBoard board = boardMapper.selectById(userId);
        List<CreatorQueueSlot> slots = slotMapper.selectList(new LambdaQueryWrapper<CreatorQueueSlot>()
                .eq(CreatorQueueSlot::getCreatorUserId, userId)
                .orderByAsc(CreatorQueueSlot::getSortOrder)
                .orderByAsc(CreatorQueueSlot::getId)
                .last("LIMIT 100"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("board", board);
        out.put("slots", slots == null ? List.of() : slots);
        return out;
    }

    private void assertEnabled() {
        if (!configService.getBoolean("feature.commission_board.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Commission boards are currently disabled");
        }
    }

    private String cleanPlain(String raw, int max) {
        String s = raw == null ? "" : (safety == null ? raw : safety.sanitizePlainText(raw));
        s = s == null ? "" : s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    private String cleanMarkdown(String raw, int max) {
        String s = raw == null ? "" : (safety == null ? raw : safety.sanitizeMarkdownText(raw));
        s = s == null ? "" : s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    static void validateHttpsUrl(String raw) {
        if (raw.length() > 500) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "URL exceeds max length");
        }
        try {
            URI uri = URI.create(raw);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getHost().isBlank()
                    || uri.getUserInfo() != null || uri.getRawUserInfo() != null) {
                throw new IllegalArgumentException("invalid https url");
            }
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Must be a valid HTTPS URL without credentials");
        }
    }
}
