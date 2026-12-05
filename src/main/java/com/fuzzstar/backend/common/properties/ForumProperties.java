package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 论坛（版区/主题/回复）限制项。正文一律存 Markdown 原文，由前端渲染。
 */
@ConfigurationProperties(prefix = "fuzstar.forum")
public record ForumProperties(
        Integer titleMaxLength,
        Integer contentMaxLength,
        Integer tagsMax,
        Integer tagMaxLength,
        Integer topicsPerHour,
        Integer repliesPerHour,
        Integer pageSize,
        Integer revisionsKeep) {

    public int titleMax() {
        return titleMaxLength == null ? 150 : titleMaxLength;
    }

    public int contentMax() {
        return contentMaxLength == null ? 30000 : contentMaxLength;
    }

    public int tagsLimit() {
        return tagsMax == null ? 5 : tagsMax;
    }

    public int tagMax() {
        return tagMaxLength == null ? 20 : tagMaxLength;
    }

    public int topicLimit() {
        return topicsPerHour == null ? 10 : topicsPerHour;
    }

    public int replyLimit() {
        return repliesPerHour == null ? 60 : repliesPerHour;
    }

    public int page() {
        return pageSize == null ? 20 : pageSize;
    }

    public int keepRevisions() {
        return revisionsKeep == null ? 20 : revisionsKeep;
    }
}
