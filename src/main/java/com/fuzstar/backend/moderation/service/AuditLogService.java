package com.fuzstar.backend.moderation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.moderation.mapper.AuditLogMapper;
import com.fuzstar.backend.moderation.model.AuditLog;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Append-only tamper-evident audit trail backed by Jackson 3 JsonMapper.
 * Each entry stores the previous entry hash and its own SHA-256 over canonical fields
 * (including deterministically key-sorted JSONB details so PostgreSQL JSONB reformatting
 * never causes false positives). Writes are serialized with a PostgreSQL advisory lock.
 */
@Service
public class AuditLogService {
    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);
    private static final String GENESIS = "GENESIS";
    private static final int VERIFY_BATCH = 500;

    private final AuditLogMapper auditLogMapper;
    private final JsonMapper jsonMapper;
    private final ClientIpResolver clientIpResolver;

    public AuditLogService(AuditLogMapper auditLogMapper, JsonMapper jsonMapper) {
        this(auditLogMapper, jsonMapper, null);
    }

    @Autowired
    public AuditLogService(AuditLogMapper auditLogMapper,
                           JsonMapper jsonMapper,
                           @Autowired(required = false) ClientIpResolver clientIpResolver) {
        this.auditLogMapper = auditLogMapper;
        this.jsonMapper = jsonMapper;
        this.clientIpResolver = clientIpResolver;
    }

    public static String computeEntryHash(String prevHash, Long actorId, String action,
                                          String targetType, String targetId, String detailsJson,
                                          String ipHash, String traceId) {
        String canonical = (prevHash == null ? GENESIS : prevHash) + "\n"
                + (actorId == null ? "" : actorId) + "\n"
                + nullSafe(action) + "\n"
                + nullSafe(targetType) + "\n"
                + nullSafe(targetId) + "\n"
                + nullSafe(detailsJson) + "\n"
                + nullSafe(ipHash) + "\n"
                + nullSafe(traceId);
        return HashUtils.sha256Hex(canonical);
    }

    public String canonicalizeJson(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return "{}";
        }
        try {
            JsonNode node = jsonMapper.readTree(rawJson);
            return jsonMapper.writeValueAsString(toCanonical(node));
        } catch (Exception e) {
            return rawJson;
        }
    }

    private Object toCanonical(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isObject()) {
            TreeMap<String, Object> sorted = new TreeMap<>();
            node.properties().forEach(entry -> sorted.put(entry.getKey(), toCanonical(entry.getValue())));
            return sorted;
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>(node.size());
            node.forEach(item -> list.add(toCanonical(item)));
            return list;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isIntegralNumber()) {
            return node.bigIntegerValue();
        }
        if (node.isFloatingPointNumber()) {
            return node.decimalValue();
        }
        return node.asString();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long actorId, String action, String targetType, Object targetId, Map<String, Object> details) {
        record(actorId, action, targetType, targetId, details, null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long actorId, String action, String targetType, Object targetId,
                       Map<String, Object> details, String explicitIpHash) {
        try {
            String rawDetails = (details == null || details.isEmpty()) ? "{}" : jsonMapper.writeValueAsString(details);
            String detailsJson = canonicalizeJson(rawDetails);
            String ipHash = explicitIpHash;
            if (ipHash == null) {
                String ip = resolveClientIp();
                ipHash = ip == null ? "" : HashUtils.sha256Hex(ip);
            }
            String traceId = MDC.get("traceId");
            if (traceId == null) traceId = "";

            auditLogMapper.lockAuditChain();
            AuditLog latest = auditLogMapper.selectLatest();
            String prevHash = (latest == null || latest.getEntryHash() == null || latest.getEntryHash().isBlank())
                    ? GENESIS : latest.getEntryHash();

            AuditLog entry = new AuditLog();
            entry.setActorId(actorId);
            entry.setAction(action);
            entry.setTargetType(targetType == null ? "" : targetType);
            entry.setTargetId(targetId == null ? "" : String.valueOf(targetId));
            entry.setDetails(detailsJson);
            entry.setIpHash(ipHash);
            entry.setTraceId(traceId);
            entry.setPrevHash(prevHash);
            entry.setEntryHash(computeEntryHash(prevHash, actorId, action, entry.getTargetType(),
                    entry.getTargetId(), detailsJson, ipHash, traceId));
            entry.setCreatedAt(OffsetDateTime.now());
            auditLogMapper.insert(entry);
        } catch (Exception e) {
            log.error("Audit record failed action={} targetType={}: {}", action, targetType, e.getMessage());
        }
    }

    public Map<String, Object> verifyChain() {
        long total = auditLogMapper.countAll();
        String expectedPrev = GENESIS;
        long offset = 0;
        long checked = 0;
        Long firstBrokenId = null;
        String lastHash = GENESIS;
        while (true) {
            List<AuditLog> batch = auditLogMapper.selectBatchOrdered(offset, VERIFY_BATCH);
            if (batch == null || batch.isEmpty()) break;
            for (AuditLog e : batch) {
                if (e.getEntryHash() == null || e.getEntryHash().isBlank()) {
                    // Legacy rows created before the V10 hash-chain migration are not part of the chain.
                    continue;
                }
                String canonicalDetails = canonicalizeJson(e.getDetails());
                String recomputed = computeEntryHash(e.getPrevHash(), e.getActorId(), e.getAction(),
                        e.getTargetType(), e.getTargetId(), canonicalDetails, e.getIpHash(), e.getTraceId());
                boolean prevOk = expectedPrev.equals(e.getPrevHash());
                boolean hashOk = recomputed.equals(e.getEntryHash());
                if ((!prevOk || !hashOk) && firstBrokenId == null) {
                    firstBrokenId = e.getId();
                }
                expectedPrev = e.getEntryHash() == null ? "" : e.getEntryHash();
                lastHash = expectedPrev;
                checked++;
            }
            offset += batch.size();
            if (batch.size() < VERIFY_BATCH) break;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("valid", firstBrokenId == null);
        result.put("total", total);
        result.put("checked", checked);
        result.put("firstBrokenId", firstBrokenId);
        result.put("lastHash", lastHash);
        return result;
    }

    public List<AuditLog> listRecent(String action, int limit) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        return auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .eq(action != null && !action.isBlank(), AuditLog::getAction, action)
                .orderByDesc(AuditLog::getCreatedAt)
                .last("LIMIT " + safeLimit));
    }

    /** Audits relevant to a single user support/360 view: entries targeting the user or performed by them. */
    public List<AuditLog> listRecentForUser(Long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        String uid = String.valueOf(userId);
        return auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .and(w -> w.and(t -> t.eq(AuditLog::getTargetType, "USER").eq(AuditLog::getTargetId, uid))
                        .or()
                        .eq(AuditLog::getActorId, userId))
                .orderByDesc(AuditLog::getCreatedAt)
                .last("LIMIT " + safeLimit));
    }

    private String resolveClientIp() {
        if (clientIpResolver == null) return null;
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes sra) {
            HttpServletRequest request = sra.getRequest();
            return clientIpResolver.resolve(request);
        }
        return null;
    }

    private static String nullSafe(String s) { return s == null ? "" : s; }
}
