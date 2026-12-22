package com.fuzstar.backend.audit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fuzstar.backend.audit.mapper.HashChainAuditLogMapper;
import com.fuzstar.backend.audit.model.AuditLog;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.common.util.HashUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Append-only tamper-evident audit trail (PR4): each entry stores the previous entry
 * hash and its own SHA-256 over the canonical fields, serialized with a PostgreSQL
 * transaction-level advisory lock so concurrent writers cannot fork the chain.
 */
@Service
public class AuditService {
    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private static final String GENESIS = "GENESIS";
    private static final int VERIFY_BATCH = 500;

    private final HashChainAuditLogMapper auditLogMapper;
    private final ObjectMapper objectMapper;
    private final ClientIpResolver clientIpResolver;

    public AuditService(HashChainAuditLogMapper auditLogMapper, ObjectMapper objectMapper,
                        ClientIpResolver clientIpResolver) {
        this.auditLogMapper = auditLogMapper;
        this.objectMapper = objectMapper;
        this.clientIpResolver = clientIpResolver;
    }

    @Autowired
    public AuditService(HashChainAuditLogMapper auditLogMapper, ClientIpResolver clientIpResolver) {
        this(auditLogMapper, new ObjectMapper(), clientIpResolver);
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

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(Long actorId, String action, String targetType, String targetId, Map<String, Object> details) {
        try {
            String detailsJson = objectMapper.writeValueAsString(details == null ? Map.of() : details);
            String ip = resolveClientIp();
            String ipHash = ip == null ? "" : HashUtils.sha256Hex(ip);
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
            entry.setTargetId(targetId == null ? "" : targetId);
            entry.setDetails(detailsJson);
            entry.setIpHash(ipHash);
            entry.setTraceId(traceId);
            entry.setPrevHash(prevHash);
            entry.setEntryHash(computeEntryHash(prevHash, actorId, action, entry.getTargetType(),
                    entry.getTargetId(), detailsJson, ipHash, traceId));
            entry.setCreatedAt(OffsetDateTime.now());
            auditLogMapper.insert(entry);
        } catch (Exception e) {
            // Audit must never leak secrets; log concise failure without request payload.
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
                // Rows written before the hash-chain migration have no entry_hash; skip legacy prefix rows.
                if (e.getEntryHash() == null || e.getEntryHash().isBlank()) {
                    continue;
                }
                String recomputed = computeEntryHash(e.getPrevHash(), e.getActorId(), e.getAction(),
                        e.getTargetType(), e.getTargetId(), e.getDetails(), e.getIpHash(), e.getTraceId());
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

    private String resolveClientIp() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes sra) {
            HttpServletRequest request = sra.getRequest();
            return clientIpResolver.resolve(request);
        }
        return null;
    }

    private static String nullSafe(String s) { return s == null ? "" : s; }
}
