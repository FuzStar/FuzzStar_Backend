package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 互动（评论/点赞/关注）限制项。表情反应白名单一并放这里。
 */
@ConfigurationProperties(prefix = "fuzstar.interact")
public record InteractProperties(
        Integer commentMaxLength,
        Integer commentPageSize,
        Integer commentsPerHour,
        List<String> reactionEmojis) {

    public int maxComment() {
        return commentMaxLength == null ? 500 : commentMaxLength;
    }

    public int commentPage() {
        return commentPageSize == null ? 20 : commentPageSize;
    }

    public int commentLimit() {
        return commentsPerHour == null ? 30 : commentsPerHour;
    }

    public List<String> allowedReactions() {
        return reactionEmojis == null || reactionEmojis.isEmpty()
                ? List.of("👍", "❤️", "😂", "😮", "😢", "🎉", "🔥")
                : reactionEmojis;
    }
}
