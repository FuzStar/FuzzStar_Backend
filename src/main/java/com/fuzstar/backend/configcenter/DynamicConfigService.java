package com.fuzstar.backend.configcenter;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.mapper.SystemConfigMapper;
import com.fuzstar.backend.moderation.service.AuditLogService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class DynamicConfigService {
    private static final String CACHE_PREFIX = "fs:cfg:";
    private static final Duration CACHE_TTL = Duration.ofMinutes(10);

    private final SystemConfigMapper mapper;
    private final StringRedisTemplate redis;
    private final AuditLogService auditLogService;
    private final Cache<String, String> localCache = Caffeine.newBuilder()
            .maximumSize(1_000).expireAfterWrite(Duration.ofSeconds(5)).build();
    private final Cache<String, Map<String, String>> publicCache = Caffeine.newBuilder()
            .maximumSize(4).expireAfterWrite(Duration.ofSeconds(10)).build();

    public DynamicConfigService(SystemConfigMapper mapper, StringRedisTemplate redis) {
        this(mapper, redis, null);
    }

    @Autowired
    public DynamicConfigService(SystemConfigMapper mapper, StringRedisTemplate redis, AuditLogService auditLogService) {
        this.mapper = mapper;
        this.redis = redis;
        this.auditLogService = auditLogService;
    }

    public String getRequired(String key) {
        String local = localCache.getIfPresent(key);
        if (local != null) return local;
        String cacheKey = CACHE_PREFIX + key;
        String cached = redis.opsForValue().get(cacheKey);
        if (cached != null) {
            localCache.put(key, cached);
            return cached;
        }
        SystemConfig cfg = mapper.selectById(key);
        if (cfg == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Missing required dynamic config: " + key);
        }
        redis.opsForValue().set(cacheKey, cfg.getConfigValue(), CACHE_TTL);
        localCache.put(key, cfg.getConfigValue());
        return cfg.getConfigValue();
    }

    public String getString(String key) {
        return getRequired(key);
    }

    public String getString(String key, String defaultValue) {
        try {
            String v = getRequired(key);
            return v != null ? v : defaultValue;
        } catch (BusinessException e) {
            return defaultValue;
        }
    }

    public int getInt(String key) {
        return Integer.parseInt(getRequired(key).trim());
    }

    public int getInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(getRequired(key).trim());
        } catch (BusinessException | NumberFormatException e) {
            return defaultValue;
        }
    }

    public long getLong(String key) {
        return Long.parseLong(getRequired(key).trim());
    }

    public boolean getBoolean(String key) {
        return Boolean.parseBoolean(getRequired(key).trim());
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        try {
            String v = getRequired(key);
            return v != null ? Boolean.parseBoolean(v.trim()) : defaultValue;
        } catch (BusinessException e) {
            return defaultValue;
        }
    }

    /**
     * Evaluates boolean or gradual-rollout feature flags:
     * - "true" / "false"
     * - "ALLOWLIST:1,2,3"
     * - "ROLLOUT:25" (deterministic 0..99 bucket by key + userId)
     */
    public boolean isFeatureEnabledForUser(String key, Long userId) {
        String raw = getRequired(key).trim();
        if ("true".equalsIgnoreCase(raw)) return true;
        if ("false".equalsIgnoreCase(raw)) return false;
        if (raw.regionMatches(true, 0, "ALLOWLIST:", 0, 10)) {
            if (userId == null) return false;
            String uid = String.valueOf(userId);
            return Arrays.stream(raw.substring(10).split(","))
                    .map(String::trim)
                    .anyMatch(uid::equals);
        }
        if (raw.regionMatches(true, 0, "ROLLOUT:", 0, 8)) {
            if (userId == null) return false;
            try {
                int pct = Integer.parseInt(raw.substring(8).trim());
                if (pct <= 0) return false;
                if (pct >= 100) return true;
                int bucket = Math.floorMod((key + ":" + userId).hashCode(), 100);
                return bucket < pct;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return Boolean.parseBoolean(raw);
    }

    public List<String> getCsvList(String key) {
        String raw = getRequired(key);
        if (raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    public List<SystemConfig> listAll(String category) {
        LambdaQueryWrapper<SystemConfig> q = new LambdaQueryWrapper<SystemConfig>()
                .eq(category != null && !category.isBlank(), SystemConfig::getCategory, category)
                .orderByAsc(SystemConfig::getCategory, SystemConfig::getConfigKey);
        return mapper.selectList(q);
    }

    public Map<String, String> getPublicConfigs() {
        Map<String, String> cached = publicCache.getIfPresent("public");
        if (cached != null) return cached;
        List<SystemConfig> list = mapper.selectList(new LambdaQueryWrapper<SystemConfig>()
                .eq(SystemConfig::getIsPublic, true));
        Map<String, String> result = list.stream()
                .filter(c -> !isSensitiveKey(c.getConfigKey()))
                .collect(Collectors.toUnmodifiableMap(SystemConfig::getConfigKey, SystemConfig::getConfigValue));
        publicCache.put("public", result);
        return result;
    }

    @Transactional
    public SystemConfig updateConfig(String key, String value, Long operatorId) {
        if (key == null || key.isBlank() || key.length() > 128) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid config key");
        }
        if (value == null || value.length() > 4096) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Config value is missing or too long");
        }
        SystemConfig existing = mapper.selectById(key);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Config key not found: " + key);
        }
        validateValueType(existing.getValueType(), value);
        validateSafetyBounds(key, value);
        String oldValue = existing.getConfigValue();
        existing.setConfigValue(value);
        existing.setUpdatedBy(operatorId);
        existing.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(existing);
        redis.delete(CACHE_PREFIX + key);
        localCache.invalidate(key);
        publicCache.invalidateAll();
        if (auditLogService != null) {
            boolean sensitive = isSensitiveKey(key);
            String auditOld = sensitive ? "***REDACTED***" : (oldValue == null ? "" : oldValue);
            String auditNew = sensitive ? "***REDACTED***" : value;
            auditLogService.record(operatorId, "CONFIG_UPDATED", "SYSTEM_CONFIG", key,
                    Map.of("oldValue", auditOld, "newValue", auditNew), null);
        }
        return existing;
    }

    private boolean isSensitiveKey(String key) {
        if (key == null) return false;
        String lower = key.toLowerCase();
        return lower.contains("secret") || lower.contains("key")
                || lower.contains("password") || lower.contains("token");
    }

    private void validateSafetyBounds(String key, String value) {
        if ("auth.cors.allowed_origins".equals(key) && value != null && value.contains("*")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Wildcard CORS origin is forbidden");
        }
        if ("auth.refresh.cookie_name".equals(key) && (value == null || !value.matches("^[A-Za-z0-9_-]{1,64}$"))) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid refresh cookie name");
        }
        if ("auth.refresh.cookie_same_site".equals(key) && value != null
                && !("Strict".equalsIgnoreCase(value) || "Lax".equalsIgnoreCase(value) || "None".equalsIgnoreCase(value))) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid refresh cookie SameSite value");
        }
        if (("auth.lockout.max_failures".equals(key) || "auth.jwt.refresh_ttl_seconds".equals(key)
                || "auth.jwt.access_ttl_seconds".equals(key) || "auth.otp.max_attempts".equals(key))
                && Long.parseLong(value.trim()) <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, key + " must be positive");
        }
    }

    private void validateValueType(String valueType, String value) {
        try {
            switch (valueType) {
                case "INTEGER" -> Long.parseLong(value.trim());
                case "BOOLEAN" -> {
                    if (!"true".equalsIgnoreCase(value.trim()) && !"false".equalsIgnoreCase(value.trim())) {
                        throw new IllegalArgumentException("Expected true/false");
                    }
                }
                default -> {}
            }
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Invalid value for type " + valueType + ": " + e.getMessage());
        }
    }
}
