package com.fuzstar.backend.identity.sms;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.ratelimit.RateLimit;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/users/me/phone")
@Tag(name = "Phone Binding SPI (Stores Hash Only)")
public class PhoneVerificationController {

    private final PhoneVerificationService phoneVerificationService;

    public PhoneVerificationController(PhoneVerificationService phoneVerificationService) {
        this.phoneVerificationService = phoneVerificationService;
    }

    @PostMapping("/send-otp")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Send SMS binding OTP via configured identity.sms.provider")
    public ApiResponse<Void> sendOtp(@Valid @RequestBody SendPhoneOtpRequest req,
                                     @AuthenticationPrincipal AuthPrincipal principal) {
        phoneVerificationService.sendOtp(principal.userId(), req.phone());
        return ApiResponse.ok();
    }

    @PostMapping("/bind")
    @RateLimit(configKey = "ratelimit.auth_per_minute")
    @Operation(summary = "Verify SMS OTP and bind phone_hash only (no plaintext phone stored)")
    public ApiResponse<Void> bind(@Valid @RequestBody BindPhoneRequest req,
                                  @AuthenticationPrincipal AuthPrincipal principal) {
        phoneVerificationService.bind(principal.userId(), req.phone(), req.otpCode());
        return ApiResponse.ok();
    }

    public record SendPhoneOtpRequest(@NotBlank @Pattern(regexp = "^[0-9+\\-]{6,20}$") String phone) {}
    public record BindPhoneRequest(@NotBlank @Pattern(regexp = "^[0-9+\\-]{6,20}$") String phone,
                                   @NotBlank @Size(max = 16) String otpCode) {}
}
