package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 应用级配置，前缀 fuzstar。
 */
@ConfigurationProperties(prefix = "fuzstar")
public record FuzzstarProperties(Database database) {

    public record Database(String type) {
    }
}
