package com.fuzstar.backend.compliance.legal.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.compliance.legal.mapper.LegalDocumentMapper;
import com.fuzstar.backend.compliance.legal.mapper.UserLegalConsentMapper;
import com.fuzstar.backend.compliance.legal.model.LegalDocument;
import com.fuzstar.backend.compliance.legal.model.UserLegalConsent;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

@Service
public class LegalConsentService {

    private final LegalDocumentMapper documentMapper;
    private final UserLegalConsentMapper consentMapper;
    private final AuditLogService auditLogService;

    public LegalConsentService(LegalDocumentMapper documentMapper,
                               UserLegalConsentMapper consentMapper,
                               AuditLogService auditLogService) {
        this.documentMapper = documentMapper;
        this.consentMapper = consentMapper;
        this.auditLogService = auditLogService;
    }

    public List<LegalDocument> listActive() {
        return documentMapper.selectList(new LambdaQueryWrapper<LegalDocument>()
                .eq(LegalDocument::getActive, true)
                .orderByAsc(LegalDocument::getDocType)
                .orderByDesc(LegalDocument::getPublishedAt));
    }

    @Transactional
    public LegalDocument publishVersion(String docType,
                                        String version,
                                        String title,
                                        String contentMarkdown,
                                        boolean requireReconsent,
                                        Long adminId) {
        String type = normalizeDocType(docType);
        String ver = requireNonBlank(version, "version");
        String body = contentMarkdown == null ? "" : contentMarkdown;
        String sha256 = HashUtils.sha256Hex(body);

        // Deactivate previous active versions of the same docType
        List<LegalDocument> existing = documentMapper.selectList(new LambdaQueryWrapper<LegalDocument>()
                .eq(LegalDocument::getDocType, type)
                .eq(LegalDocument::getActive, true));
        for (LegalDocument old : existing) {
            old.setActive(false);
            documentMapper.updateById(old);
        }

        LegalDocument doc = new LegalDocument();
        doc.setDocType(type);
        doc.setVersion(ver);
        doc.setTitle(requireNonBlank(title, "title"));
        doc.setContentMarkdown(body);
        doc.setContentSha256(sha256);
        doc.setRequireReconsent(requireReconsent);
        doc.setActive(true);
        doc.setPublishedBy(adminId);
        doc.setPublishedAt(OffsetDateTime.now());
        documentMapper.insert(doc);

        if (auditLogService != null) {
            auditLogService.record(adminId, "LEGAL_DOC_PUBLISHED", "LEGAL_DOCUMENT", type + ":" + ver,
                    Map.of("docType", type, "version", ver, "requireReconsent", requireReconsent, "sha256", sha256));
        }
        return doc;
    }

    @Transactional
    public UserLegalConsent acceptDocument(Long userId, String docType, String version, String rawIp, String userAgent) {
        String type = normalizeDocType(docType);
        String ver = requireNonBlank(version, "version");
        LegalDocument doc = documentMapper.selectOne(new LambdaQueryWrapper<LegalDocument>()
                .eq(LegalDocument::getDocType, type)
                .eq(LegalDocument::getVersion, ver)
                .last("LIMIT 1"));
        if (doc == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Legal document version not found");
        }

        UserLegalConsent consent = new UserLegalConsent();
        consent.setUserId(userId);
        consent.setDocType(type);
        consent.setDocVersion(ver);
        consent.setContentSha256(doc.getContentSha256());
        consent.setIpMasked(PiiProtectionService.maskIp(rawIp));
        consent.setUserAgent(truncate(userAgent, 255));
        consent.setConsentedAt(OffsetDateTime.now());
        consentMapper.insert(consent);

        if (auditLogService != null) {
            auditLogService.record(userId, "LEGAL_CONSENT_ACCEPTED", "LEGAL_DOCUMENT", type + ":" + ver,
                    Map.of("docType", type, "version", ver, "sha256", doc.getContentSha256()));
        }
        return consent;
    }

    @Transactional
    public void withdrawConsent(Long userId, String docType, String version) {
        String type = normalizeDocType(docType);
        String ver = requireNonBlank(version, "version");
        List<UserLegalConsent> rows = consentMapper.selectList(new LambdaQueryWrapper<UserLegalConsent>()
                .eq(UserLegalConsent::getUserId, userId)
                .eq(UserLegalConsent::getDocType, type)
                .eq(UserLegalConsent::getDocVersion, ver)
                .isNull(UserLegalConsent::getWithdrawnAt));
        OffsetDateTime now = OffsetDateTime.now();
        for (UserLegalConsent row : rows) {
            row.setWithdrawnAt(now);
            consentMapper.updateById(row);
        }
        if (auditLogService != null) {
            auditLogService.record(userId, "LEGAL_CONSENT_WITHDRAWN", "LEGAL_DOCUMENT", type + ":" + ver,
                    Map.of("docType", type, "version", ver));
        }
    }

    public List<LegalDocument> listPendingMandatoryConsents(Long userId) {
        List<LegalDocument> active = documentMapper.selectList(new LambdaQueryWrapper<LegalDocument>()
                .eq(LegalDocument::getActive, true)
                .eq(LegalDocument::getRequireReconsent, true));
        if (active.isEmpty()) {
            return List.of();
        }
        List<UserLegalConsent> userConsents = consentMapper.selectList(new LambdaQueryWrapper<UserLegalConsent>()
                .eq(UserLegalConsent::getUserId, userId)
                .isNull(UserLegalConsent::getWithdrawnAt));
        Set<String> accepted = new HashSet<>();
        for (UserLegalConsent c : userConsents) {
            accepted.add(c.getDocType() + ":" + c.getDocVersion());
        }
        List<LegalDocument> pending = new ArrayList<>();
        for (LegalDocument doc : active) {
            if (!accepted.contains(doc.getDocType() + ":" + doc.getVersion())) {
                pending.add(doc);
            }
        }
        return pending;
    }

    public List<UserLegalConsent> listUserHistory(Long userId) {
        return consentMapper.selectList(new LambdaQueryWrapper<UserLegalConsent>()
                .eq(UserLegalConsent::getUserId, userId)
                .orderByDesc(UserLegalConsent::getConsentedAt));
    }

    private String normalizeDocType(String docType) {
        if (docType == null || docType.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "docType is required");
        }
        return docType.trim().toUpperCase(Locale.ROOT);
    }

    private String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, field + " is required");
        }
        return value.trim();
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}
