package com.fuzstar.backend.forum.model;

import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("forum_topic_subscriptions")
public class ForumTopicSubscription {
    private Long topicId;
    private Long userId;
    private String level; // WATCHING, TRACKING, NORMAL, MUTED
    private OffsetDateTime updatedAt;

    public Long getTopicId() { return topicId; }
    public void setTopicId(Long topicId) { this.topicId = topicId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getLevel() { return level; }
    public void setLevel(String level) { this.level = level; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
