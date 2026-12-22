package com.fuzstar.backend.configcenter;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.mapper.SystemConfigMapper;
import com.fuzstar.backend.moderation.service.AuditLogService;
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
        String cacheKey = CACHE_PREFIX + key;
        String cached = redis.opsForValue().get(cacheKey);
        if (cached != null) {
            return cached;
        }
        SystemConfig cfg = mapper.selectById(key);
        if (cfg == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Missing required dynamic config: " + key);
        }
        redis.opsForValue().set(cacheKey, cfg.getConfigValue(), CACHE_TTL);
        return cfg.getConfigValue();
    }

    public String getString(String key) {
        return getRequired(key);
    }

    public int getInt(String key) {
        return Integer.parseInt(getRequired(key).trim());
    }

    public long getLong(String key) {
        return Long.parseLong(getRequired(key).trim());
    }

    public boolean getBoolean(String key) {
        return Boolean.parseBoolean(getRequired(key).trim());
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
        List<SystemConfig> list = mapper.selectList(new LambdaQueryWrapper<SystemConfig>()
                .eq(SystemConfig::getIsPublic, true));
        return list.stream().collect(Collectors.toMap(SystemConfig::getConfigKey, SystemConfig::getConfigValue));
    }

    @Transactional
    public SystemConfig updateConfig(String key, String value, Long operatorId) {
        SystemConfig existing = mapper.selectById(key);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Config key not found: " + key);
        }
        validateValueType(existing.getValueType(), value);
        String oldValue = existing.getConfigValue();
        existing.setConfigValue(value);
        existing.setUpdatedBy(operatorId);
        existing.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(existing);
        redis.delete(CACHE_PREFIX + key);
        if (auditLogService != null) {
            auditLogService.record(operatorId, "CONFIG_UPDATED", "SYSTEM_CONFIG", key,
                    Map.of("oldValue", oldValue == null ? "" : oldValue, "newValue", value), null);
        }
        return existing;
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
