package com.fuzstar.backend.community.logic.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "content_warnings", autoResultMap = true)
public class ContentWarning {
    @TableId(type = IdType.INPUT)
    private Long id;
    private String targetType;
    private Long targetId;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> cwTags;
    private String summaryNote;
    private Long createdBy;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public Long getTargetId() { return targetId; }
    public void setTargetId(Long targetId) { this.targetId = targetId; }
    public List<String> getCwTags() { return cwTags; }
    public void setCwTags(List<String> cwTags) { this.cwTags = cwTags; }
    public String getSummaryNote() { return summaryNote; }
    public void setSummaryNote(String summaryNote) { this.summaryNote = summaryNote; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
