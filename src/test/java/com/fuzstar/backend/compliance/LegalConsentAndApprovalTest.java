package com.fuzstar.backend.compliance;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.compliance.approval.mapper.AdminApprovalRequestMapper;
import com.fuzstar.backend.compliance.approval.model.AdminApprovalRequest;
import com.fuzstar.backend.compliance.approval.service.FourEyesApprovalService;
import com.fuzstar.backend.compliance.legal.mapper.LegalDocumentMapper;
import com.fuzstar.backend.compliance.legal.mapper.UserLegalConsentMapper;
import com.fuzstar.backend.compliance.legal.model.LegalDocument;
import com.fuzstar.backend.compliance.legal.model.UserLegalConsent;
import com.fuzstar.backend.compliance.legal.service.LegalConsentService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LegalConsentAndApprovalTest {

    @Test
    void publishAndAcceptLegalDocumentShouldHashAndMaskIp() {
        LegalDocumentMapper docMapper = mock(LegalDocumentMapper.class);
        UserLegalConsentMapper consentMapper = mock(UserLegalConsentMapper.class);
        AuditLogService audit = mock(AuditLogService.class);

        when(docMapper.selectList(any())).thenReturn(List.of());
        LegalConsentService svc = new LegalConsentService(docMapper, consentMapper, audit);

        LegalDocument doc = svc.publishVersion("tos", "2.0", "TOS v2", "Updated terms body", true, 1L);
        assertThat(doc.getDocType()).isEqualTo("TOS");
        assertThat(doc.getContentSha256()).hasSize(64);
        assertThat(doc.getRequireReconsent()).isTrue();
        verify(docMapper).insert(any(LegalDocument.class));

        when(docMapper.selectOne(any())).thenReturn(doc);
        UserLegalConsent consent = svc.acceptDocument(42L, "TOS", "2.0", "192.168.1.55", "JUnit/1.0");
        assertThat(consent.getIpMasked()).isEqualTo("192.168.1.*");
        assertThat(consent.getContentSha256()).isEqualTo(doc.getContentSha256());
        verify(consentMapper).insert(any(UserLegalConsent.class));
    }

    @Test
    void fourEyesApprovalShouldBlockSelfApprovalAndAllowSecondAdmin() {
        AdminApprovalRequestMapper mapper = mock(AdminApprovalRequestMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        AuditLogService audit = mock(AuditLogService.class);
        when(cfg.getInt("security.four_eyes.expiry_hours")).thenReturn(24);

        FourEyesApprovalService svc = new FourEyesApprovalService(mapper, cfg, audit);
        AdminApprovalRequest pending = svc.submit(10L, "BAN_PERMANENT", "USER", "99", "{}", "Severe violation");
        pending.setId(500L);
        pending.setExpiresAt(OffsetDateTime.now().plusHours(2));

        when(mapper.selectById(500L)).thenReturn(pending);

        assertThatThrownBy(() -> svc.approve(500L, 10L, "self approve"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        AdminApprovalRequest approved = svc.approve(500L, 20L, "verified evidence");
        assertThat(approved.getStatus()).isEqualTo("APPROVED");
        assertThat(approved.getReviewedBy()).isEqualTo(20L);
        verify(mapper, atLeastOnce()).updateById(any(AdminApprovalRequest.class));

        ArgumentCaptor<String> actionCap = ArgumentCaptor.forClass(String.class);
        verify(audit, atLeast(2)).record(any(), actionCap.capture(), any(), any(), any());
        assertThat(actionCap.getAllValues()).contains("FOUR_EYES_SUBMITTED", "FOUR_EYES_APPROVED");
    }
}
