package com.fuzstar.backend.configcenter;

import com.fuzstar.backend.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import com.fuzstar.backend.configcenter.mapper.SystemConfigMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class DynamicConfigServiceTest {

    @SuppressWarnings("unchecked")
    @Test
    void shouldReturnCachedValueAndEvictOnUpdate() {
        SystemConfigMapper mapper = mock(SystemConfigMapper.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get("fs:cfg:moderation.mode")).thenReturn("REVIEW_THEN_POST");

        DynamicConfigService service = new DynamicConfigService(mapper, redis);
        assertThat(service.getString("moderation.mode")).isEqualTo("REVIEW_THEN_POST");
        verifyNoInteractions(mapper);

        SystemConfig cfg = new SystemConfig();
        cfg.setConfigKey("moderation.mode");
        cfg.setConfigValue("REVIEW_THEN_POST");
        cfg.setValueType("STRING");
        when(mapper.selectById("moderation.mode")).thenReturn(cfg);

        service.updateConfig("moderation.mode", "POST_THEN_REVIEW", 1L);
        verify(redis).delete("fs:cfg:moderation.mode");
    }

    @SuppressWarnings("unchecked")
    @Test
    void shouldRejectInvalidIntegerType() {
        SystemConfigMapper mapper = mock(SystemConfigMapper.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        SystemConfig cfg = new SystemConfig();
        cfg.setConfigKey("deletion.cooling_off_days");
        cfg.setValueType("INTEGER");
        when(mapper.selectById("deletion.cooling_off_days")).thenReturn(cfg);

        DynamicConfigService service = new DynamicConfigService(mapper, redis);
        assertThatThrownBy(() -> service.updateConfig("deletion.cooling_off_days", "not-a-number", 1L))
                .isInstanceOf(BusinessException.class);
    }
}
