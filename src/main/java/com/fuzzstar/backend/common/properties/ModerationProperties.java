package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 内容治理配置。管理员名单走环境变量，不引入角色表，兼容两种数据库的表结构演进限制。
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
