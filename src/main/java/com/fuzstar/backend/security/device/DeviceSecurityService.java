package com.fuzstar.backend.security.device;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Map;

@Service
public class DeviceSecurityService {
    private final JdbcTemplate jdbcTemplate;
    private final DynamicConfigService configService;

    public DeviceSecurityService(JdbcTemplate jdbcTemplate, DynamicConfigService configService) {
        this.jdbcTemplate = jdbcTemplate;
        this.configService = configService;
    }

    public Map<String, Object> labelDevice(Long userId, String familyId, String label) {
        int updated = jdbcTemplate.update(
                "UPDATE user_session_families SET device_label = ? WHERE family_id = ? AND user_id = ?",
                label.trim(), familyId, userId);
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Session device not found");
        }
        return Map.of("familyId", familyId, "deviceLabel", label.trim());
    }

    public Map<String, Object> trustDevice(Long userId, String familyId, boolean trusted) {
        int days = Math.max(1, configService.getInt("security.device.trusted_days", 30));
        OffsetDateTime until = trusted ? OffsetDateTime.now().plusDays(days) : null;
        int updated = jdbcTemplate.update(
                "UPDATE user_session_families SET trusted_until = ? WHERE family_id = ? AND user_id = ?",
                until, familyId, userId);
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Session device not found");
        }
        return Map.of("familyId", familyId, "trusted", trusted, "trustedUntil", until == null ? "" : until.toString());
    }
}
