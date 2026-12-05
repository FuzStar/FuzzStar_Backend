package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 互动（评论/点赞/关注）限制项。
 */
@ConfigurationProperties(prefix = "fuzstar.interact")
public record InteractProperties(
        Integer commentMaxLength,
        Integer commentPageSize,
        Integer commentsPerHour) {

    public int maxComment() {
        return commentMaxLength == null ? 500 : commentMaxLength;
    }

    public int commentPage() {
        return commentPageSize == null ? 20 : commentPageSize;
    }

    public int commentLimit() {
        return commentsPerHour == null ? 30 : commentsPerHour;
    }
}
