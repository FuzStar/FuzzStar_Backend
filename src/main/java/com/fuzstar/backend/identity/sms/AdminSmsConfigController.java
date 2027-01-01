package com.fuzstar.backend.identity.sms;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.common.security.PiiProtectionService;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.security.stepup.StepUpAuthService;
import org.springframework.beans.factory.annotation.Autowired;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/admin/sms")
@PreAuthorize("@rbac.hasPerm('sms:write')")
@Tag(name = "Admin - Multi-Provider SMS Configuration")
public class AdminSmsConfigController {

    private static final Set<String> SECRET_CONFIG_KEYS = Set.of(
            "sms.aliyun.access_key_secret",
            "sms.aliyun_dypns.access_key_secret",
            "sms.smsbao.api_key",
            "sms.tencent.secret_key"
    );

    private static final Map<String, Set<String>> ALLOWED_PROVIDER_KEYS = Map.of(
            "ALIYUN_SMS", Set.of("sms.aliyun.endpoint", "sms.aliyun.access_key_id", "sms.aliyun.access_key_secret",
                    "sms.aliyun.sign_name", "sms.aliyun.template_code", "sms.aliyun.template_param_key"),
            "ALIYUN_DYPNS", Set.of("sms.aliyun_dypns.endpoint", "sms.aliyun_dypns.access_key_id",
                    "sms.aliyun_dypns.access_key_secret", "sms.aliyun_dypns.scheme_name",
                    "sms.aliyun_dypns.sign_name", "sms.aliyun_dypns.template_code",
                    "sms.aliyun_dypns.code_length", "sms.aliyun_dypns.valid_time_seconds"),
            "SMSBAO", Set.of("sms.smsbao.endpoint", "sms.smsbao.username", "sms.smsbao.api_key", "sms.smsbao.content_template"),
            "TENCENT_SMS", Set.of("sms.tencent.endpoint", "sms.tencent.region", "sms.tencent.secret_id",
                    "sms.tencent.secret_key", "sms.tencent.sdk_app_id", "sms.tencent.sign_name", "sms.tencent.template_id")
    );

    private final DynamicConfigService configService;
    private final PiiProtectionService pii;
    private final Map<String, SmsVerificationGateway> gateways;
    private final StepUpAuthService stepUpAuthService;

    public AdminSmsConfigController(DynamicConfigService configService,
                                    PiiProtectionService pii,
                                    List<SmsVerificationGateway> gatewayList,
                                    StepUpAuthService stepUpAuthService) {
        this.configService = configService;
        this.pii = pii;
        this.stepUpAuthService = stepUpAuthService;
        Map<String, SmsVerificationGateway> map = new LinkedHashMap<>();
        for (SmsVerificationGateway g : gatewayList) {
            map.put(g.providerName().toUpperCase(Locale.ROOT), g);
        }
        this.gateways = map;
    }

    @GetMapping("/providers")
    @Operation(summary = "List SMS providers, active selection, and masked configuration status")
    public ApiResponse<Map<String, Object>> listProviders() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (SmsVerificationGateway g : gateways.values()) {
            String name = g.providerName().toUpperCase(Locale.ROOT);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("provider", name);
            item.put("configured", g.isConfigured());
            item.put("supportsExternalVerify", g.supportsExternalVerify());
            Set<String> keys = ALLOWED_PROVIDER_KEYS.getOrDefault(name, Set.of());
            Map<String, Object> settings = new LinkedHashMap<>();
            for (String k : keys) {
                String val = configService.getString(k);
                if (SECRET_CONFIG_KEYS.contains(k)) {
                    settings.put(k, val != null && !val.isBlank() ? "***CONFIGURED***" : "");
                } else {
                    settings.put(k, val == null ? "" : val);
                }
            }
            item.put("settings", settings);
            items.add(item);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("activeProvider", configService.getString("identity.sms.provider"));
        out.put("dryRunEnabled", configService.getBoolean("sms.dry_run.enabled"));
        out.put("providers", items);
        return ApiResponse.ok(out);
    }

    @PutMapping("/active")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Switch active SMS provider and dry-run mode")
    public ApiResponse<Map<String, Object>> setActive(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @Valid @RequestBody ActiveProviderRequest req) {
        if (stepUpAuthService != null) {
            stepUpAuthService.enforceIfConfigured(principal.userId());
        }
        String provider = req.provider().trim().toUpperCase(Locale.ROOT);
        if (!gateways.containsKey(provider)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported SMS provider: " + provider);
        }
        configService.updateConfig("identity.sms.provider", provider, principal.userId());
        if (req.dryRunEnabled() != null) {
            configService.updateConfig("sms.dry_run.enabled", String.valueOf(req.dryRunEnabled()), principal.userId());
        }
        return listProviders();
    }

    @PutMapping("/providers/{provider}")
    @RateLimit(configKey = "ratelimit.write_per_minute")
    @Operation(summary = "Update SMS provider settings (secrets encrypted at rest)")
    public ApiResponse<Map<String, Object>> updateProvider(@AuthenticationPrincipal AuthPrincipal principal,
                                                           @PathVariable String provider,
                                                           @RequestBody Map<String, String> values) {
        if (stepUpAuthService != null) {
            stepUpAuthService.enforceIfConfigured(principal.userId());
        }
        String norm = provider.trim().toUpperCase(Locale.ROOT);
        Set<String> allowed = ALLOWED_PROVIDER_KEYS.get(norm);
        if (allowed == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported SMS provider: " + norm);
        }
        if (values != null) {
            for (Map.Entry<String, String> e : values.entrySet()) {
                String k = e.getKey();
                if (!allowed.contains(k)) {
                    throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Disallowed config key for " + norm + ": " + k);
                }
                String raw = e.getValue() == null ? "" : e.getValue().trim();
                if (SECRET_CONFIG_KEYS.contains(k)) {
                    if (!raw.isEmpty()) {
                        configService.updateConfig(k, pii.encrypt(raw), principal.userId());
                    }
                } else {
                    configService.updateConfig(k, raw, principal.userId());
                }
            }
        }
        return listProviders();
    }

    public record ActiveProviderRequest(@NotBlank @Size(max = 32) String provider, Boolean dryRunEnabled) {}
}
