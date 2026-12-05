package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 兽设档案配置。物种列表只是给前端的建议项，不限制用户自由填写。
 */
@ConfigurationProperties(prefix = "fuzstar.profile")
public record ProfileProperties(
        List<String> speciesOptions,
        Integer backstoryMaxLength,
        List<String> privacyLabels) {

    public int maxBackstory() {
        return backstoryMaxLength == null ? 5000 : backstoryMaxLength;
    }
}
