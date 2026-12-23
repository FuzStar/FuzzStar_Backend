package com.fuzstar.backend.mail.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.mail.mapper.EmailTemplateMapper;
import com.fuzstar.backend.mail.model.EmailTemplate;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.fuzstar.backend.security.auth.EmailTemplateService;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Database-backed SMTP configuration & custom email template engine.
 * Supports {{variable}} substitution with automatic HTML escaping in HTML bodies.
 */
@Service
public class DynamicMailService {

    private final EmailTemplateMapper templateMapper;
    private final DynamicConfigService configService;
    private final PiiProtectionService piiProtectionService;
    private final ObjectProvider<JavaMailSender> fallbackSenderProvider;
    private final BootstrapProperties bootstrapProps;
    private final AuditLogService auditLogService;

    @Autowired
    public DynamicMailService(EmailTemplateMapper templateMapper,
                              DynamicConfigService configService,
                              PiiProtectionService piiProtectionService,
                              ObjectProvider<JavaMailSender> fallbackSenderProvider,
                              BootstrapProperties bootstrapProps,
                              @Autowired(required = false) AuditLogService auditLogService) {
        this.templateMapper = templateMapper;
        this.configService = configService;
        this.piiProtectionService = piiProtectionService;
        this.fallbackSenderProvider = fallbackSenderProvider;
        this.bootstrapProps = bootstrapProps;
        this.auditLogService = auditLogService;
    }

    public List<EmailTemplate> listTemplates() {
        return templateMapper.selectList(new LambdaQueryWrapper<EmailTemplate>()
                .orderByAsc(EmailTemplate::getTemplateCode));
    }

    public EmailTemplate getTemplate(String code) {
        String key = normalizeCode(code);
        EmailTemplate tpl = templateMapper.selectById(key);
        if (tpl == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Email template not found: " + key);
        }
        return tpl;
    }

    @Transactional
    public EmailTemplate upsertTemplate(String code, String name, String subjectTemplate,
                                        String htmlTemplate, String textTemplate,
                                        String variablesHint, boolean enabled, Long adminId) {
        String key = normalizeCode(code);
        EmailTemplate existing = templateMapper.selectById(key);
        EmailTemplate row = existing == null ? new EmailTemplate() : existing;
        row.setTemplateCode(key);
        row.setName(name.trim());
        row.setSubjectTemplate(subjectTemplate.trim());
        row.setHtmlTemplate(htmlTemplate == null ? "" : htmlTemplate);
        row.setTextTemplate(textTemplate == null ? "" : textTemplate);
        row.setVariablesHint(variablesHint == null ? "" : variablesHint.trim());
        row.setEnabled(enabled);
        row.setUpdatedBy(adminId);
        row.setUpdatedAt(OffsetDateTime.now());
        if (existing == null) templateMapper.insert(row); else templateMapper.updateById(row);

        if (auditLogService != null) {
            auditLogService.record(adminId, "EMAIL_TEMPLATE_UPDATED", "EMAIL_TEMPLATE", key, Map.of("enabled", enabled));
        }
        return row;
    }

    @Transactional
    public void deleteTemplate(String code, Long adminId) {
        String key = normalizeCode(code);
        templateMapper.deleteById(key);
        if (auditLogService != null) {
            auditLogService.record(adminId, "EMAIL_TEMPLATE_DELETED", "EMAIL_TEMPLATE", key, Map.of());
        }
    }

    public EmailTemplateService.RenderedEmail renderFromDbIfEnabled(String code, Map<String, String> variables) {
        String key = normalizeCode(code);
        EmailTemplate tpl = templateMapper.selectById(key);
        if (tpl == null || !Boolean.TRUE.equals(tpl.getEnabled())) {
            return null;
        }
        return render(tpl, variables);
    }

    public EmailTemplateService.RenderedEmail renderTemplate(String code, Map<String, String> variables) {
        return render(getTemplate(code), variables);
    }

    private EmailTemplateService.RenderedEmail render(EmailTemplate tpl, Map<String, String> variables) {
        Map<String, String> vars = new HashMap<>();
        String brand = configService.getString("mail.brand.name");
        vars.put("brand", (brand == null || brand.isBlank()) ? "FuzzStar" : brand);
        if (variables != null) {
            vars.putAll(variables);
        }
        String subject = substitute(tpl.getSubjectTemplate(), vars, false);
        String html = substitute(tpl.getHtmlTemplate(), vars, true);
        String text = substitute(tpl.getTextTemplate(), vars, false);
        return new EmailTemplateService.RenderedEmail(subject, html, text);
    }

    public Map<String, Object> getMailConfigMasked() {
        String encPwd = configService.getString("mail.smtp.password");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dynamicEnabled", configService.getBoolean("mail.dynamic.enabled"));
        out.put("host", configService.getString("mail.smtp.host"));
        out.put("port", configService.getInt("mail.smtp.port"));
        out.put("username", configService.getString("mail.smtp.username"));
        out.put("passwordConfigured", encPwd != null && !encPwd.isBlank());
        out.put("auth", configService.getBoolean("mail.smtp.auth"));
        out.put("starttls", configService.getBoolean("mail.smtp.starttls"));
        out.put("ssl", configService.getBoolean("mail.smtp.ssl"));
        out.put("fromAddress", configService.getString("mail.from.address"));
        out.put("fromName", configService.getString("mail.from.name"));
        out.put("brandName", configService.getString("mail.brand.name"));
        return out;
    }

    @Transactional
    public Map<String, Object> updateMailConfig(MailConfigUpdate req, Long adminId) {
        if (req.dynamicEnabled() != null) configService.updateConfig("mail.dynamic.enabled", String.valueOf(req.dynamicEnabled()), adminId);
        if (req.host() != null) configService.updateConfig("mail.smtp.host", req.host().trim(), adminId);
        if (req.port() != null) configService.updateConfig("mail.smtp.port", String.valueOf(req.port()), adminId);
        if (req.username() != null) configService.updateConfig("mail.smtp.username", req.username().trim(), adminId);
        if (req.password() != null && !req.password().isBlank()) {
            configService.updateConfig("mail.smtp.password", piiProtectionService.encrypt(req.password()), adminId);
        }
        if (req.auth() != null) configService.updateConfig("mail.smtp.auth", String.valueOf(req.auth()), adminId);
        if (req.starttls() != null) configService.updateConfig("mail.smtp.starttls", String.valueOf(req.starttls()), adminId);
        if (req.ssl() != null) configService.updateConfig("mail.smtp.ssl", String.valueOf(req.ssl()), adminId);
        if (req.fromAddress() != null) configService.updateConfig("mail.from.address", req.fromAddress().trim(), adminId);
        if (req.fromName() != null) configService.updateConfig("mail.from.name", req.fromName().trim(), adminId);
        if (req.brandName() != null) configService.updateConfig("mail.brand.name", req.brandName().trim(), adminId);
        return getMailConfigMasked();
    }

    public JavaMailSender resolveMailSender() {
        if (!configService.getBoolean("mail.dynamic.enabled")) {
            return fallbackSenderProvider == null ? null : fallbackSenderProvider.getIfAvailable();
        }
        JavaMailSenderImpl impl = new JavaMailSenderImpl();
        impl.setHost(configService.getString("mail.smtp.host"));
        impl.setPort(configService.getInt("mail.smtp.port"));
        String user = configService.getString("mail.smtp.username");
        String encPwd = configService.getString("mail.smtp.password");
        if (user != null && !user.isBlank()) {
            impl.setUsername(user);
        }
        if (encPwd != null && !encPwd.isBlank()) {
            impl.setPassword(piiProtectionService.decrypt(encPwd));
        }
        impl.setDefaultEncoding(StandardCharsets.UTF_8.name());
        Properties props = impl.getJavaMailProperties();
        props.put("mail.smtp.auth", String.valueOf(configService.getBoolean("mail.smtp.auth")));
        props.put("mail.smtp.starttls.enable", String.valueOf(configService.getBoolean("mail.smtp.starttls")));
        props.put("mail.smtp.ssl.enable", String.valueOf(configService.getBoolean("mail.smtp.ssl")));
        props.put("mail.smtp.connectiontimeout", "5000");
        props.put("mail.smtp.timeout", "8000");
        props.put("mail.smtp.writetimeout", "8000");
        return impl;
    }

    public String resolveFromAddress() {
        if (configService.getBoolean("mail.dynamic.enabled")) {
            String from = configService.getString("mail.from.address");
            if (from != null && !from.isBlank()) {
                return from.trim();
            }
        }
        return bootstrapProps == null ? "noreply@fuzzstar.local" : bootstrapProps.getMailFrom();
    }

    public void sendTemplatedEmail(String to, String templateCode, Map<String, String> vars) {
        JavaMailSender sender = resolveMailSender();
        if (sender == null) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Mail sender is not configured");
        }
        EmailTemplateService.RenderedEmail rendered = renderTemplate(templateCode, vars);
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(resolveFromAddress());
            helper.setTo(to.trim());
            helper.setSubject(rendered.subject());
            helper.setText(rendered.plainText(), rendered.html());
            sender.send(message);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Failed to send email: " + e.getMessage());
        }
    }

    static String substitute(String template, Map<String, String> vars, boolean htmlEscape) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        String out = template;
        for (Map.Entry<String, String> e : vars.entrySet()) {
            String val = e.getValue() == null ? "" : e.getValue();
            if (htmlEscape) {
                val = EmailTemplateService.escape(val);
            }
            out = out.replace("{{" + e.getKey() + "}}", val);
        }
        return out;
    }

    private String normalizeCode(String code) {
        if (code == null || code.isBlank() || !code.trim().matches("^[A-Za-z0-9_]{2,64}$")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid email template code");
        }
        return code.trim().toUpperCase(Locale.ROOT);
    }

    public record MailConfigUpdate(Boolean dynamicEnabled, String host, Integer port, String username,
                                   String password, Boolean auth, Boolean starttls, Boolean ssl,
                                   String fromAddress, String fromName, String brandName) {}
}
