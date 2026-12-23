package com.fuzstar.backend.mail;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.growth.mapper.GrowthLevelConfigMapper;
import com.fuzstar.backend.growth.mapper.UserGrowthAccountMapper;
import com.fuzstar.backend.growth.mapper.UserPointLedgerMapper;
import com.fuzstar.backend.growth.service.GrowthAndPointsService;
import com.fuzstar.backend.mail.mapper.EmailTemplateMapper;
import com.fuzstar.backend.mail.model.EmailTemplate;
import com.fuzstar.backend.mail.service.DynamicMailService;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.EmailTemplateService;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DynamicMailAndTemplateTest {

    @Test
    void customDbTemplateShouldRenderAndHtmlEscapeVariables() {
        EmailTemplateMapper mapper = mock(EmailTemplateMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        AuditLogService audit = mock(AuditLogService.class);
        PiiProtectionService pii = new PiiProtectionService("test-secret-key-0123456789abcdef", null);
        when(cfg.getString("mail.brand.name")).thenReturn("星绒社区");

        EmailTemplate tpl = new EmailTemplate();
        tpl.setTemplateCode("WELCOME");
        tpl.setName("Welcome");
        tpl.setSubjectTemplate("Hi {{username}} at {{brand}}");
        tpl.setHtmlTemplate("<p>{{username}}</p>");
        tpl.setTextTemplate("Hello {{username}}");
        tpl.setEnabled(true);
        when(mapper.selectById("WELCOME")).thenReturn(tpl);

        DynamicMailService svc = new DynamicMailService(mapper, cfg, pii, null, null, audit);
        EmailTemplateService.RenderedEmail out = svc.renderFromDbIfEnabled(
                "WELCOME", Map.of("username", "<script>alert(1)</script>"));
        assertThat(out).isNotNull();
        assertThat(out.subject()).contains("星绒社区");
        assertThat(out.html()).contains("&lt;script&gt;alert(1)&lt;/script&gt;").doesNotContain("<script>");
    }

    @Test
    void smtpPasswordShouldBeEncryptedOnSaveAndMaskedOnRead() {
        EmailTemplateMapper mapper = mock(EmailTemplateMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);
        AuditLogService audit = mock(AuditLogService.class);
        PiiProtectionService pii = new PiiProtectionService("test-secret-key-0123456789abcdef", null);

        DynamicMailService svc = new DynamicMailService(mapper, cfg, pii, null, null, audit);
        svc.updateMailConfig(new DynamicMailService.MailConfigUpdate(
                true, "smtp.example.com", 587, "user", "SuperSecretSmtp!", true, true, false,
                "noreply@example.com", "FuzzStar", "星绒社区"), 1L);

        verify(cfg).updateConfig(eq("mail.smtp.password"), argThat(v -> v.startsWith("pii:v1:") && !v.contains("SuperSecretSmtp!")), eq(1L));

        when(cfg.getString("mail.smtp.password")).thenReturn(pii.encrypt("SuperSecretSmtp!"));
        Map<String, Object> masked = svc.getMailConfigMasked();
        assertThat(masked.get("passwordConfigured")).isEqualTo(true);
        assertThat(masked).doesNotContainKey("password");
    }

    @Test
    void deleteLevelShouldProtectBaseLevelOne() {
        UserGrowthAccountMapper acc = mock(UserGrowthAccountMapper.class);
        UserPointLedgerMapper ledger = mock(UserPointLedgerMapper.class);
        GrowthLevelConfigMapper lv = mock(GrowthLevelConfigMapper.class);
        DynamicConfigService cfg = mock(DynamicConfigService.class);

        GrowthAndPointsService svc = new GrowthAndPointsService(acc, ledger, lv, cfg);
        assertThatThrownBy(() -> svc.deleteLevel(1))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.BAD_REQUEST);

        svc.deleteLevel(99);
        verify(lv).deleteById(99);
    }
}
