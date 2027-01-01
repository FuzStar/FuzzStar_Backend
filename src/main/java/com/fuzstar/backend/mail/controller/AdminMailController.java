package com.fuzstar.backend.mail.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.mail.model.EmailTemplate;
import com.fuzstar.backend.mail.service.DynamicMailService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.auth.EmailTemplateService;
import com.fuzstar.backend.security.stepup.StepUpAuthService;
import org.springframework.beans.factory.annotation.Autowired;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/mail")
@PreAuthorize("@rbac.hasPerm('mail:write')")
@Tag(name = "Admin - Dynamic Mail Config & Custom Templates")
public class AdminMailController {

    private final DynamicMailService mailService;
    private final StepUpAuthService stepUpAuthService;

    public AdminMailController(DynamicMailService mailService, StepUpAuthService stepUpAuthService) {
        this.mailService = mailService;
        this.stepUpAuthService = stepUpAuthService;
    }

    @GetMapping("/config")
    @Operation(summary = "Get dynamic SMTP mail configuration (password masked)")
    public ApiResponse<Map<String, Object>> getConfig() {
        return ApiResponse.ok(mailService.getMailConfigMasked());
    }

    @PutMapping("/config")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Update dynamic SMTP mail configuration (password encrypted at rest)")
    public ApiResponse<Map<String, Object>> updateConfig(@AuthenticationPrincipal AuthPrincipal principal,
                                                         @RequestBody DynamicMailService.MailConfigUpdate req) {
        if (stepUpAuthService != null) {
            stepUpAuthService.enforceIfConfigured(principal.userId());
        }
        return ApiResponse.ok(mailService.updateMailConfig(req, principal.userId()));
    }

    @GetMapping("/templates")
    public ApiResponse<List<EmailTemplate>> listTemplates() {
        return ApiResponse.ok(mailService.listTemplates());
    }

    @GetMapping("/templates/{code}")
    public ApiResponse<EmailTemplate> getTemplate(@PathVariable String code) {
        return ApiResponse.ok(mailService.getTemplate(code));
    }

    @PutMapping("/templates/{code}")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Create or update a custom database-backed email template")
    public ApiResponse<EmailTemplate> upsertTemplate(@AuthenticationPrincipal AuthPrincipal principal,
                                                     @PathVariable String code,
                                                     @Valid @RequestBody UpsertTemplateRequest req) {
        if (stepUpAuthService != null) {
            stepUpAuthService.enforceIfConfigured(principal.userId());
        }
        return ApiResponse.ok(mailService.upsertTemplate(
                code, req.name(), req.subjectTemplate(), req.htmlTemplate(), req.textTemplate(),
                req.variablesHint(), req.enabled() == null || req.enabled(), principal.userId()));
    }

    @DeleteMapping("/templates/{code}")
    public ApiResponse<Void> deleteTemplate(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable String code) {
        if (stepUpAuthService != null) {
            stepUpAuthService.enforceIfConfigured(principal.userId());
        }
        mailService.deleteTemplate(code, principal.userId());
        return ApiResponse.ok();
    }

    @PostMapping("/templates/{code}/preview")
    public ApiResponse<EmailTemplateService.RenderedEmail> preview(@PathVariable String code,
                                                                   @RequestBody(required = false) Map<String, String> vars) {
        return ApiResponse.ok(mailService.renderTemplate(code, vars));
    }

    @PostMapping("/test-send")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    public ApiResponse<Void> testSend(@Valid @RequestBody TestSendRequest req) {
        mailService.sendTemplatedEmail(req.to(), req.templateCode(), req.variables());
        return ApiResponse.ok();
    }

    public record UpsertTemplateRequest(@NotBlank @Size(max = 120) String name,
                                        @NotBlank @Size(max = 240) String subjectTemplate,
                                        @Size(max = 50000) String htmlTemplate,
                                        @Size(max = 10000) String textTemplate,
                                        @Size(max = 300) String variablesHint,
                                        Boolean enabled) {}
    public record TestSendRequest(@NotBlank @Email String to,
                                  @NotBlank @Size(max = 64) String templateCode,
                                  Map<String, String> variables) {}
}
