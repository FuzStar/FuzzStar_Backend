package com.fuzstar.backend.forum.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.JsonbStringTypeHandler;

import java.time.OffsetDateTime;

@TableName(value = "forum_polls", autoResultMap = true)
public class ForumPoll {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long topicId;
    private String question;
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String optionsJson;
    private Boolean multipleChoice;
    private OffsetDateTime closesAt;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTopicId() { return topicId; }
    public void setTopicId(Long topicId) { this.topicId = topicId; }
    public String getQuestion() { return question; }
    public void setQuestion(String question) { this.question = question; }
    public String getOptionsJson() { return optionsJson; }
    public void setOptionsJson(String optionsJson) { this.optionsJson = optionsJson; }
    public Boolean getMultipleChoice() { return multipleChoice; }
    public void setMultipleChoice(Boolean multipleChoice) { this.multipleChoice = multipleChoice; }
    public OffsetDateTime getClosesAt() { return closesAt; }
    public void setClosesAt(OffsetDateTime closesAt) { this.closesAt = closesAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
