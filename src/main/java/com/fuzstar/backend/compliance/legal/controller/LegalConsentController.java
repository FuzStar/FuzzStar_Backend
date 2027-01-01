package com.fuzstar.backend.compliance.legal.controller;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.common.security.ClientIpResolver;
import com.fuzstar.backend.compliance.legal.model.LegalDocument;
import com.fuzstar.backend.compliance.legal.model.UserLegalConsent;
import com.fuzstar.backend.compliance.legal.service.LegalConsentService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/compliance/legal")
@Tag(name = "Compliance - Legal Consent")
public class LegalConsentController {

    private final LegalConsentService legalConsentService;
    private final ClientIpResolver clientIpResolver;

    public LegalConsentController(LegalConsentService legalConsentService,
                                  ClientIpResolver clientIpResolver) {
        this.legalConsentService = legalConsentService;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping("/active")
    @Operation(summary = "List currently active legal documents")
    public ApiResponse<List<LegalDocument>> listActive() {
        return ApiResponse.ok(legalConsentService.listActive());
    }

    @GetMapping("/pending")
    @Operation(summary = "List mandatory legal documents awaiting user re-consent")
    public ApiResponse<List<LegalDocument>> pending(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(legalConsentService.listPendingMandatoryConsents(principal.userId()));
    }

    @GetMapping("/history")
    @Operation(summary = "List current user's legal consent ledger")
    public ApiResponse<List<UserLegalConsent>> history(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(legalConsentService.listUserHistory(principal.userId()));
    }

    @PostMapping("/accept")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Record user consent for a specific legal document version")
    public ApiResponse<UserLegalConsent> accept(@AuthenticationPrincipal AuthPrincipal principal,
                                                @Valid @RequestBody AcceptConsentRequest req,
                                                @RequestHeader(value = "User-Agent", required = false) String userAgent,
                                                HttpServletRequest request) {
        String ip = clientIpResolver.resolve(request);
        return ApiResponse.ok(legalConsentService.acceptDocument(
                principal.userId(), req.docType(), req.version(), ip, userAgent));
    }

    @PostMapping("/withdraw")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Withdraw consent for a specific legal document version")
    public ApiResponse<Void> withdraw(@AuthenticationPrincipal AuthPrincipal principal,
                                      @Valid @RequestBody AcceptConsentRequest req) {
        legalConsentService.withdrawConsent(principal.userId(), req.docType(), req.version());
        return ApiResponse.ok();
    }

    @PostMapping("/admin/publish")
    @PreAuthorize("@rbac.hasPerm('legal:manage')")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Publish a new legal document version")
    public ApiResponse<LegalDocument> publish(@AuthenticationPrincipal AuthPrincipal principal,
                                              @Valid @RequestBody PublishDocumentRequest req) {
        return ApiResponse.ok(legalConsentService.publishVersion(
                req.docType(), req.version(), req.title(), req.contentMarkdown(),
                Boolean.TRUE.equals(req.requireReconsent()), principal.userId()));
    }

    public record AcceptConsentRequest(@NotBlank @Pattern(regexp = "^[A-Za-z0-9_.-]{2,40}$") String docType,
                                       @NotBlank @Size(max = 40) String version) {}

    public record PublishDocumentRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9_.-]{2,40}$") String docType,
            @NotBlank @Size(max = 40) String version,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 200000) String contentMarkdown,
            Boolean requireReconsent
    ) {}
}
