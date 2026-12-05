package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 全文搜索配置。云托管（Elastic Cloud Serverless，API Key 认证）与自部署（Basic 认证）
 * 同一套配置，有 api-key 走 ApiKey，其次走 Basic，都没有则匿名。
 * analyzer 默认 standard（Serverless 不支持 IK 插件）；自部署装了 IK 可配 ik_max_word 提升中文召回。
 */
@ConfigurationProperties(prefix = "fuzstar.search")
public record SearchProperties(
        Boolean enabled,
        String url,
        String apiKey,
        String username,
        String password,
        String analyzer,
        String indexPrefix) {

    public boolean on() {
        return enabled != null && enabled
                && url != null && !url.isBlank();
    }

    public String analyzerName() {
        return analyzer == null || analyzer.isBlank() ? "standard" : analyzer;
    }

    public String prefix() {
        return indexPrefix == null || indexPrefix.isBlank() ? "fuzzstar" : indexPrefix;
    }
}
