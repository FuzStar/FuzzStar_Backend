package com.fuzstar.backend.fursona.deep;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.fursona.deep.mapper.FursonaGraphRelationMapper;
import com.fuzstar.backend.fursona.deep.mapper.PhotoTagDisputeMapper;
import com.fuzstar.backend.fursona.deep.model.FursonaGraphRelation;
import com.fuzstar.backend.fursona.deep.model.PhotoTagDispute;
import com.fuzstar.backend.fursona.mapper.FursonaMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import com.fuzstar.backend.fursona.transfer.mapper.FursonaOwnershipTransferMapper;
import com.fuzstar.backend.fursona.transfer.model.FursonaOwnershipTransfer;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pillar 3: Fursona transfer rule locks/freeze, OC relationship graph, and photo tag disputes/privacy takedown.
 */
@Service
public class FandomDeepLogicService {

    private static final Set<String> VALID_RELATIONS = Set.of("CP", "FAMILY", "FRIEND", "RIVAL", "SAME_WORLD");
    private static final Set<String> VALID_DISPUTES = Set.of("NOT_ME", "PRIVACY_TAKEDOWN", "MINOR_BLUR_REQUEST");

    private final FursonaMapper fursonaMapper;
    private final FursonaOwnershipTransferMapper transferMapper;
    private final FursonaGraphRelationMapper relationMapper;
    private final PhotoTagDisputeMapper disputeMapper;
    private final AuditLogService auditLogService;

    public FandomDeepLogicService(FursonaMapper fursonaMapper,
                                  FursonaOwnershipTransferMapper transferMapper,
                                  FursonaGraphRelationMapper relationMapper,
                                  PhotoTagDisputeMapper disputeMapper,
                                  AuditLogService auditLogService) {
        this.fursonaMapper = fursonaMapper;
        this.transferMapper = transferMapper;
        this.relationMapper = relationMapper;
        this.disputeMapper = disputeMapper;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public Map<String, Object> updateFursonaRules(Long actorId, Long fursonaId,
                                                  Boolean allowRetransfer, Boolean nonCommercialOnly,
                                                  String derivativePolicy) {
        Fursona sona = fursonaMapper.selectById(fursonaId);
        if (sona == null || sona.getDeletedAt() != null || !actorId.equals(sona.getOwnerUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the fursona owner can update ownership rules");
        }
        String policy = (derivativePolicy == null || derivativePolicy.isBlank())
                ? "ALLOW_WITH_CREDIT" : derivativePolicy.trim().toUpperCase(Locale.ROOT);
        boolean retransfer = allowRetransfer == null || allowRetransfer;
        boolean nonComm = nonCommercialOnly == null || nonCommercialOnly;
        sona.setAllowRetransfer(retransfer);
        sona.setNonCommercialOnly(nonComm);
        sona.setDerivativePolicy(policy);
        sona.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        fursonaMapper.updateById(sona);
        return Map.of("fursonaId", fursonaId,
                "allowRetransfer", retransfer,
                "nonCommercialOnly", nonComm,
                "derivativePolicy", policy);
    }

    @Transactional
    public Map<String, Object> freezeTransfer(Long actorId, Long transferId, boolean frozen, String reason) {
        FursonaOwnershipTransfer transfer = transferMapper.selectById(transferId);
        if (transfer == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Transfer record not found");
        }
        String cleanReason = reason == null ? "" : reason.trim();
        transfer.setFrozen(frozen);
        transfer.setFrozenReason(cleanReason);
        transfer.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        transferMapper.updateById(transfer);

        auditLogService.record(actorId, frozen ? "FURSONA_TRANSFER_FROZEN" : "FURSONA_TRANSFER_UNFROZEN",
                "FURSONA_TRANSFER", transferId, Map.of("reason", cleanReason));
        return Map.of("transferId", transferId, "frozen", frozen);
    }

    @Transactional
    public Map<String, Object> addRelation(Long actorId, Long fursonaId, Long relatedFursonaId, String rawType, String note) {
        if (fursonaId.equals(relatedFursonaId)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Cannot relate a fursona to itself");
        }
        String relType = rawType == null ? "" : rawType.trim().toUpperCase(Locale.ROOT);
        if (!VALID_RELATIONS.contains(relType)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid relationType: " + relType);
        }
        Fursona sona = fursonaMapper.selectById(fursonaId);
        if (sona == null || sona.getDeletedAt() != null || !actorId.equals(sona.getOwnerUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the fursona owner can add relations");
        }
        String cleanNote = note == null ? "" : note.trim();
        FursonaGraphRelation existing = relationMapper.selectOne(new LambdaQueryWrapper<FursonaGraphRelation>()
                .eq(FursonaGraphRelation::getFursonaId, fursonaId)
                .eq(FursonaGraphRelation::getRelatedFursonaId, relatedFursonaId)
                .eq(FursonaGraphRelation::getRelationType, relType));
        if (existing == null) {
            FursonaGraphRelation entity = new FursonaGraphRelation();
            entity.setId(IdWorker.getId());
            entity.setFursonaId(fursonaId);
            entity.setRelatedFursonaId(relatedFursonaId);
            entity.setRelationType(relType);
            entity.setNote(cleanNote);
            entity.setCreatedBy(actorId);
            entity.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));
            relationMapper.insert(entity);
        } else {
            existing.setNote(cleanNote);
            relationMapper.updateById(existing);
        }
        return Map.of("fursonaId", fursonaId, "relatedFursonaId", relatedFursonaId, "relationType", relType);
    }

    public List<Map<String, Object>> listRelations(Long fursonaId) {
        return relationMapper.selectList(new LambdaQueryWrapper<FursonaGraphRelation>()
                        .eq(FursonaGraphRelation::getFursonaId, fursonaId)
                        .orderByDesc(FursonaGraphRelation::getCreatedAt)
                        .last("LIMIT 100"))
                .stream()
                .map(r -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", r.getId());
                    row.put("fursona_id", r.getFursonaId());
                    row.put("related_fursona_id", r.getRelatedFursonaId());
                    row.put("relation_type", r.getRelationType());
                    row.put("note", r.getNote());
                    row.put("created_at", r.getCreatedAt());
                    return row;
                })
                .toList();
    }

    @Transactional
    public Map<String, Object> submitPhotoTagDispute(Long reporterId, Long artworkId, Long fursonaId,
                                                     String rawType, String reason) {
        String disputeType = rawType == null ? "" : rawType.trim().toUpperCase(Locale.ROOT);
        if (!VALID_DISPUTES.contains(disputeType)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid disputeType: " + disputeType);
        }
        long id = IdWorker.getId();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        PhotoTagDispute entity = new PhotoTagDispute();
        entity.setId(id);
        entity.setArtworkId(artworkId);
        entity.setFursonaId(fursonaId);
        entity.setReporterUserId(reporterId);
        entity.setDisputeType(disputeType);
        entity.setReason(reason == null ? "" : reason.trim());
        entity.setStatus("OPEN");
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        disputeMapper.insert(entity);
        return Map.of("id", id, "artworkId", artworkId, "disputeType", disputeType, "status", "OPEN");
    }

    @Transactional
    public Map<String, Object> resolvePhotoTagDispute(Long moderatorId, Long disputeId, boolean approve, String note) {
        PhotoTagDispute dispute = disputeMapper.selectById(disputeId);
        if (dispute == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Photo tag dispute not found");
        }
        String status = approve ? "RESOLVED" : "REJECTED";
        String cleanNote = note == null ? "" : note.trim();
        dispute.setStatus(status);
        dispute.setHandledBy(moderatorId);
        dispute.setResolutionNote(cleanNote);
        dispute.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        disputeMapper.updateById(dispute);

        auditLogService.record(moderatorId, "PHOTO_TAG_DISPUTE_" + status,
                "PHOTO_TAG_DISPUTE", disputeId, Map.of("note", cleanNote));
        return Map.of("disputeId", disputeId, "status", status);
    }
}
