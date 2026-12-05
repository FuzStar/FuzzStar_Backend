package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 内容治理配置。adminUserIds 是超管白名单：独立于 t_role 角色体系，
 * 作为兜底通路，权限判定统一走 AccessControl。
 */
@ConfigurationProperties(prefix = "fuzstar.moderation")
public record ModerationProperties(
        List<Long> adminUserIds,
        Integer reportDescriptionMax,
        Integer reportsPerHour,
        Integer reportPageSize) {

    public boolean isAdmin(long userId) {
        return adminUserIds() != null && adminUserIds().contains(userId);
    }

    public int maxDescription() {
        return reportDescriptionMax == null ? 200 : reportDescriptionMax;
    }

    public int reportLimit() {
        return reportsPerHour == null ? 10 : reportsPerHour;
    }

    public int pageSize() {
        return reportPageSize == null ? 20 : reportPageSize;
    }
}
