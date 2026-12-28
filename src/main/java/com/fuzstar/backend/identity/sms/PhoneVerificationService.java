package com.fuzstar.backend.identity.sms;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.identity.mapper.UserMapper;
import com.fuzstar.backend.identity.model.User;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class PhoneVerificationService {

    private static final String PREFIX = "fs:sms:otp:";
    private static final String COOLDOWN_PREFIX = "fs:sms:cd:";
    private static final String ATTEMPT_PREFIX = "fs:sms:att:";
    private static final DefaultRedisScript<Long> CONSUME_IF_EQUALS = new DefaultRedisScript<>(
            "if redis.call('GET', KEYS[1]) == ARGV[1] then redis.call('DEL', KEYS[1]); return 1 else return 0 end",
            Long.class);

    private final DynamicConfigService configService;
    private final Map<String, SmsVerificationGateway> gateways;
    private final StringRedisTemplate redis;
    private final UserMapper userMapper;

    public PhoneVerificationService(DynamicConfigService configService,
                                    List<SmsVerificationGateway> list,
                                    StringRedisTemplate redis,
                                    UserMapper userMapper) {
        this.configService = configService;
        this.gateways = list.stream()
                .collect(Collectors.toMap(g -> g.providerName().toUpperCase(), Function.identity()));
        this.redis = redis;
        this.userMapper = userMapper;
    }

    public void sendOtp(Long userId, String phone) {
        String provider = configService.getString("identity.sms.provider").trim().toUpperCase();
        SmsVerificationGateway gw = gateways.getOrDefault(provider, gateways.get("DISABLED"));
        if (gw == null || "DISABLED".equalsIgnoreCase(gw.providerName())) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "SMS provider is not configured");
        }
        String phoneHash = HashUtils.sha256Hex(phone);
        String cdKey = COOLDOWN_PREFIX + userId + ":" + phoneHash;
        Boolean acquired = redis.opsForValue().setIfAbsent(cdKey, "1",
                Duration.ofSeconds(configService.getInt("auth.otp.cooldown_seconds")));
        if (!Boolean.TRUE.equals(acquired)) {
            throw new BusinessException(ErrorCode.OTP_COOLDOWN);
        }
        String code = HashUtils.randomNumericCode(6);
        try {
            gw.sendCode(phone, code);
            redis.opsForValue().set(PREFIX + userId + ":" + phoneHash,
                    HashUtils.sha256Hex(code), Duration.ofSeconds(configService.getInt("auth.otp.ttl_seconds")));
            redis.delete(ATTEMPT_PREFIX + userId + ":" + phoneHash);
        } catch (RuntimeException e) {
            redis.delete(cdKey);
            redis.delete(PREFIX + userId + ":" + phoneHash);
            throw e;
        }
    }

    public void bind(Long userId, String phone, String rawOtpCode) {
        String phoneHash = HashUtils.sha256Hex(phone);
        String key = PREFIX + userId + ":" + phoneHash;
        String attKey = ATTEMPT_PREFIX + userId + ":" + phoneHash;
        Long attempts = redis.opsForValue().increment(attKey);
        if (attempts != null && attempts == 1L) {
            redis.expire(attKey, Duration.ofSeconds(configService.getInt("auth.otp.ttl_seconds")));
        }
        if (attempts != null && attempts > configService.getInt("auth.otp.max_attempts")) {
            redis.delete(key);
            redis.delete(attKey);
            throw new BusinessException(ErrorCode.OTP_INVALID, "Too many failed verification attempts");
        }
        String supplied = rawOtpCode == null ? "" : rawOtpCode.trim();
        if (supplied.isEmpty() || supplied.length() > 16) {
            throw new BusinessException(ErrorCode.OTP_INVALID);
        }
        User u = userMapper.selectById(userId);
        if (u == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "User not found");
        }
        Long boundElsewhere = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getPhoneHash, phoneHash)
                .ne(User::getId, userId)
                .isNull(User::getDeletedAt));
        if (boundElsewhere != null && boundElsewhere > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "This phone number is already bound to another account");
        }
        Long consumed = redis.execute(CONSUME_IF_EQUALS, List.of(key), HashUtils.sha256Hex(supplied));
        if (consumed == null || consumed != 1L) {
            throw new BusinessException(ErrorCode.OTP_INVALID);
        }
        u.setPhoneHash(phoneHash);
        u.setUpdatedAt(OffsetDateTime.now());
        userMapper.updateById(u);
        redis.delete(attKey);
    }
}
