package com.fuzstar.backend.fursona.deep;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    private final JdbcTemplate jdbcTemplate;
    private final AuditLogService auditLogService;

    public FandomDeepLogicService(JdbcTemplate jdbcTemplate, AuditLogService auditLogService) {
        this.jdbcTemplate = jdbcTemplate;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public Map<String, Object> updateFursonaRules(Long actorId, Long fursonaId,
                                                  Boolean allowRetransfer, Boolean nonCommercialOnly,
                                                  String derivativePolicy) {
        Long ownerId = jdbcTemplate.queryForObject(
                "SELECT owner_user_id FROM fursonas WHERE id = ? AND deleted_at IS NULL", Long.class, fursonaId);
        if (ownerId == null || !ownerId.equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the fursona owner can update ownership rules");
        }
        String policy = (derivativePolicy == null || derivativePolicy.isBlank())
                ? "ALLOW_WITH_CREDIT" : derivativePolicy.trim().toUpperCase(Locale.ROOT);
        jdbcTemplate.update("""
                UPDATE fursonas SET allow_retransfer = ?, non_commercial_only = ?, derivative_policy = ?, updated_at = NOW()
                WHERE id = ?
                """,
                allowRetransfer == null || allowRetransfer,
                nonCommercialOnly == null || nonCommercialOnly,
                policy, fursonaId);
        return Map.of("fursonaId", fursonaId,
                "allowRetransfer", allowRetransfer == null || allowRetransfer,
                "nonCommercialOnly", nonCommercialOnly == null || nonCommercialOnly,
                "derivativePolicy", policy);
    }

    @Transactional
    public Map<String, Object> freezeTransfer(Long actorId, Long transferId, boolean frozen, String reason) {
        int updated = jdbcTemplate.update(
                "UPDATE fursona_ownership_transfers SET frozen = ?, frozen_reason = ?, updated_at = NOW() WHERE id = ?",
                frozen, reason == null ? "" : reason.trim(), transferId);
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Transfer record not found");
        }
        if (auditLogService != null) {
            auditLogService.record(actorId, frozen ? "FURSONA_TRANSFER_FROZEN" : "FURSONA_TRANSFER_UNFROZEN",
                    "FURSONA_TRANSFER", transferId, Map.of("reason", reason == null ? "" : reason.trim()));
        }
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
        Long ownerId = jdbcTemplate.queryForObject(
                "SELECT owner_user_id FROM fursonas WHERE id = ? AND deleted_at IS NULL", Long.class, fursonaId);
        if (ownerId == null || !ownerId.equals(actorId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the fursona owner can add relations");
        }
        long id = IdWorker.getId();
        jdbcTemplate.update("""
                INSERT INTO fursona_graph_relations (id, fursona_id, related_fursona_id, relation_type, note, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, NOW())
                ON CONFLICT (fursona_id, related_fursona_id, relation_type) DO UPDATE SET note = EXCLUDED.note
                """, id, fursonaId, relatedFursonaId, relType, note == null ? "" : note.trim(), actorId);
        return Map.of("fursonaId", fursonaId, "relatedFursonaId", relatedFursonaId, "relationType", relType);
    }

    public List<Map<String, Object>> listRelations(Long fursonaId) {
        return jdbcTemplate.queryForList("""
                SELECT id, fursona_id, related_fursona_id, relation_type, note, created_at
                FROM fursona_graph_relations WHERE fursona_id = ? ORDER BY created_at DESC LIMIT 100
                """, fursonaId);
    }

    @Transactional
    public Map<String, Object> submitPhotoTagDispute(Long reporterId, Long artworkId, Long fursonaId,
                                                     String rawType, String reason) {
        String disputeType = rawType == null ? "" : rawType.trim().toUpperCase(Locale.ROOT);
        if (!VALID_DISPUTES.contains(disputeType)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid disputeType: " + disputeType);
        }
        long id = IdWorker.getId();
        jdbcTemplate.update("""
                INSERT INTO photo_tag_disputes (id, artwork_id, fursona_id, reporter_user_id, dispute_type, reason, status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 'OPEN', NOW(), NOW())
                """, id, artworkId, fursonaId, reporterId, disputeType, reason == null ? "" : reason.trim());
        return Map.of("id", id, "artworkId", artworkId, "disputeType", disputeType, "status", "OPEN");
    }

    @Transactional
    public Map<String, Object> resolvePhotoTagDispute(Long moderatorId, Long disputeId, boolean approve, String note) {
        String status = approve ? "RESOLVED" : "REJECTED";
        int updated = jdbcTemplate.update("""
                UPDATE photo_tag_disputes SET status = ?, handled_by = ?, resolution_note = ?, updated_at = NOW()
                WHERE id = ?
                """, status, moderatorId, note == null ? "" : note.trim(), disputeId);
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Photo tag dispute not found");
        }
        if (auditLogService != null) {
            auditLogService.record(moderatorId, "PHOTO_TAG_DISPUTE_" + status,
                    "PHOTO_TAG_DISPUTE", disputeId, Map.of("note", note == null ? "" : note.trim()));
        }
        return Map.of("disputeId", disputeId, "status", status);
    }
}
