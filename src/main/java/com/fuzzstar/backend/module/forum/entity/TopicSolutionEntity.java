package com.fuzzstar.backend.module.forum.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/** 主题采纳的答案，一题一答，topic_id 即主键 */
@TableName("t_topic_solution")
public class TopicSolutionEntity {

    @TableId(type = IdType.INPUT)
    private Long topicId;
    private Long replyId;
    private Long solvedBy;
    private LocalDateTime solvedAt;

    public Long getTopicId() {
        return topicId;
    }

    public void setTopicId(Long topicId) {
        this.topicId = topicId;
    }

    public Long getReplyId() {
        return replyId;
    }

    public void setReplyId(Long replyId) {
        this.replyId = replyId;
    }

    public Long getSolvedBy() {
        return solvedBy;
    }

    public void setSolvedBy(Long solvedBy) {
        this.solvedBy = solvedBy;
    }

    public LocalDateTime getSolvedAt() {
        return solvedAt;
    }

    public void setSolvedAt(LocalDateTime solvedAt) {
        this.solvedAt = solvedAt;
    }
}
