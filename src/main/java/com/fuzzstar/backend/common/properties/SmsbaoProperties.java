package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 短信宝配置，前缀 fuzstar.smsbao。
 * 密钥类字段一律通过环境变量或 .env 注入，不得出现在代码与仓库中。
 */
@ConfigurationProperties(prefix = "fuzstar.smsbao")
public record SmsbaoProperties(String username, String apiKey, String signature, String apiBaseUrl) {
}
