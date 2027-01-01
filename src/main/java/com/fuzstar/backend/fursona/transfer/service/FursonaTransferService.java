package com.fuzstar.backend.fursona.transfer.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.transfer.mapper.FursonaOwnershipTransferMapper;
import com.fuzstar.backend.fursona.transfer.model.FursonaOwnershipTransfer;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class FursonaTransferService {

    private final FursonaOwnershipTransferMapper transferMapper;
    private final FursonaMapper fursonaMapper;
    private final UserMapper userMapper;
    private final DynamicConfigService configService;
    private final AuditLogService auditLogService;

    public FursonaTransferService(FursonaOwnershipTransferMapper transferMapper,
                                  FursonaMapper fursonaMapper,
                                  UserMapper userMapper,
                                  DynamicConfigService configService,
                                  AuditLogService auditLogService) {
        this.transferMapper = transferMapper;
        this.fursonaMapper = fursonaMapper;
        this.userMapper = userMapper;
        this.configService = configService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public FursonaOwnershipTransfer initiate(Long actorId, Long fursonaId, Long toUserId, String reason) {
        requireEnabled();
        if (actorId.equals(toUserId)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Cannot transfer a fursona to yourself");
        }
        Fursona sona = fursonaMapper.selectById(fursonaId);
        if (sona == null || sona.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Fursona not found");
        }
        if (!actorId.equals(sona.getOwnerUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the current owner can initiate ownership transfer");
        }
        if (Boolean.FALSE.equals(sona.getAllowRetransfer())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "This fursona is locked against retransfer");
        }
        if (userMapper.selectById(toUserId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Recipient user not found");
        }
        int cooldownHours = Math.max(0, configService.getInt("fursona.transfer.cooldown_hours", 72));
        OffsetDateTime now = OffsetDateTime.now();
        FursonaOwnershipTransfer row = new FursonaOwnershipTransfer();
        row.setFursonaId(fursonaId);
        row.setFromUserId(actorId);
        row.setToUserId(toUserId);
        row.setTransferReason(reason == null ? "" : reason.trim());
        row.setStatus("PENDING");
        row.setCooldownUntil(cooldownHours > 0 ? now.plusHours(cooldownHours) : now);
        row.setFrozen(false);
        row.setFrozenReason("");
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        transferMapper.insert(row);
        if (auditLogService != null) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("fursonaId", fursonaId);
            details.put("fromUserId", actorId);
            details.put("toUserId", toUserId);
            auditLogService.record(actorId, "FURSONA_TRANSFER_INITIATED", "FURSONA", fursonaId, details);
        }
        return row;
    }

    @Transactional
    public FursonaOwnershipTransfer respond(Long recipientId, Long transferId, boolean accept) {
        requireEnabled();
        FursonaOwnershipTransfer row = transferMapper.selectById(transferId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Transfer request not found");
        }
        if (!recipientId.equals(row.getToUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the recipient can respond to this transfer");
        }
        if (!"PENDING".equals(row.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "Transfer request is no longer pending");
        }
        if (Boolean.TRUE.equals(row.getFrozen())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Transfer is frozen pending dispute review");
        }
        OffsetDateTime now = OffsetDateTime.now();
        if (accept && row.getCooldownUntil() != null && row.getCooldownUntil().isAfter(now)) {
            throw new BusinessException(ErrorCode.CONFLICT, "Transfer cooldown period has not elapsed yet");
        }
        row.setRespondedAt(now);
        row.setUpdatedAt(now);
        if (accept) {
            Fursona sona = fursonaMapper.selectById(row.getFursonaId());
            if (sona == null || sona.getDeletedAt() != null || !row.getFromUserId().equals(sona.getOwnerUserId())) {
                row.setStatus("CANCELLED");
                transferMapper.updateById(row);
                throw new BusinessException(ErrorCode.CONFLICT, "Fursona ownership changed before acceptance");
            }
            sona.setOwnerUserId(recipientId);
            sona.setUpdatedAt(now);
            fursonaMapper.updateById(sona);
            row.setStatus("ACCEPTED");
        } else {
            row.setStatus("REJECTED");
        }
        transferMapper.updateById(row);
        if (auditLogService != null) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("transferId", transferId);
            details.put("accepted", accept);
            details.put("fromUserId", row.getFromUserId());
            details.put("toUserId", row.getToUserId());
            auditLogService.record(recipientId,
                    accept ? "FURSONA_TRANSFER_ACCEPTED" : "FURSONA_TRANSFER_REJECTED",
                    "FURSONA", row.getFursonaId(), details);
        }
        return row;
    }

    public List<FursonaOwnershipTransfer> getProvenance(Long fursonaId) {
        return transferMapper.selectList(new LambdaQueryWrapper<FursonaOwnershipTransfer>()
                .eq(FursonaOwnershipTransfer::getFursonaId, fursonaId)
                .orderByDesc(FursonaOwnershipTransfer::getCreatedAt)
                .last("LIMIT 100"));
    }

    private void requireEnabled() {
        if (!configService.getBoolean("feature.fursona_transfer.enabled", true)) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Fursona ownership transfer is disabled");
        }
    }
}
