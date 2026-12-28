package com.fuzstar.backend.forum.model;

import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("forum_topic_read_states")
public class ForumTopicReadState {
    private Long topicId;
    private Long userId;
    private Integer lastReadPostNumber;
    private OffsetDateTime updatedAt;

    public Long getTopicId() { return topicId; }
    public void setTopicId(Long topicId) { this.topicId = topicId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Integer getLastReadPostNumber() { return lastReadPostNumber; }
    public void setLastReadPostNumber(Integer lastReadPostNumber) { this.lastReadPostNumber = lastReadPostNumber; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
