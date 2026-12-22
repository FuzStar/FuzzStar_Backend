package com.fuzstar.backend.identity.sms;

import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/users/me/phone")
@Tag(name = "Phone Binding SPI (Stores Hash Only)")
public class PhoneVerificationController {

    private static final String PREFIX = "fs:sms:otp:";

    private final DynamicConfigService configService;
    private final Map<String, SmsVerificationGateway> gateways;
    private final StringRedisTemplate redis;
    private final UserMapper userMapper;

    public PhoneVerificationController(DynamicConfigService configService,
                                       List<SmsVerificationGateway> list,
                                       StringRedisTemplate redis,
                                       UserMapper userMapper) {
        this.configService = configService;
        this.gateways = list.stream()
                .collect(Collectors.toMap(g -> g.providerName().toUpperCase(), Function.identity()));
        this.redis = redis;
        this.userMapper = userMapper;
    }

    @PostMapping("/send-otp")
    @Operation(summary = "Send SMS binding OTP via configured identity.sms.provider")
    public ApiResponse<Void> sendOtp(@Valid @RequestBody SendPhoneOtpRequest req,
                                     @AuthenticationPrincipal AuthPrincipal principal) {
        String provider = configService.getString("identity.sms.provider").trim().toUpperCase();
        SmsVerificationGateway gw = gateways.getOrDefault(provider, gateways.get("DISABLED"));
        String code = HashUtils.randomNumericCode(6);
        gw.sendCode(req.phone(), code);
        redis.opsForValue().set(PREFIX + principal.userId() + ":" + HashUtils.sha256Hex(req.phone()),
                HashUtils.sha256Hex(code), Duration.ofSeconds(configService.getInt("auth.otp.ttl_seconds")));
        return ApiResponse.ok();
    }

    @PostMapping("/bind")
    @Operation(summary = "Verify SMS OTP and bind phone_hash only (no plaintext phone stored)")
    public ApiResponse<Void> bind(@Valid @RequestBody BindPhoneRequest req,
                                  @AuthenticationPrincipal AuthPrincipal principal) {
        String phoneHash = HashUtils.sha256Hex(req.phone());
        String key = PREFIX + principal.userId() + ":" + phoneHash;
        String expected = redis.opsForValue().get(key);
        if (expected == null || !expected.equals(HashUtils.sha256Hex(req.otpCode()))) {
            throw new BusinessException(ErrorCode.OTP_INVALID);
        }
        User u = userMapper.selectById(principal.userId());
        u.setPhoneHash(phoneHash);
        u.setUpdatedAt(OffsetDateTime.now());
        userMapper.updateById(u);
        redis.delete(key);
        return ApiResponse.ok();
    }

    public record SendPhoneOtpRequest(@NotBlank @Pattern(regexp = "^[0-9+\\-]{6,20}$") String phone) {}
    public record BindPhoneRequest(@NotBlank @Pattern(regexp = "^[0-9+\\-]{6,20}$") String phone, @NotBlank String otpCode) {}
}
