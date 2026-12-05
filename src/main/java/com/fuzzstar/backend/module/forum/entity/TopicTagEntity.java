package com.fuzzstar.backend.module.forum.entity;

import com.baomidou.mybatisplus.annotation.TableName;

/** 复合主键 (topic_id, tag_id)，不走 MP 的 Id 方法 */
@TableName("t_topic_tag")
public class TopicTagEntity {

    private Long topicId;
    private Long tagId;

    public Long getTopicId() {
        return topicId;
    }

    public void setTopicId(Long topicId) {
        this.topicId = topicId;
    }

    public Long getTagId() {
        return tagId;
    }

    public void setTagId(Long tagId) {
        this.tagId = tagId;
    }
}
