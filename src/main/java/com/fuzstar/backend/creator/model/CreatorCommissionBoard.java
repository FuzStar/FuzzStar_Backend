package com.fuzstar.backend.creator.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("creator_commission_boards")
public class CreatorCommissionBoard {
    @TableId(type = IdType.INPUT)
    private Long userId;
    private String status;
    private String headline;
    private String turnaroundNote;
    private String externalQueueUrl;
    private String rulesMarkdown;
    private OffsetDateTime updatedAt;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getHeadline() { return headline; }
    public void setHeadline(String headline) { this.headline = headline; }
    public String getTurnaroundNote() { return turnaroundNote; }
    public void setTurnaroundNote(String turnaroundNote) { this.turnaroundNote = turnaroundNote; }
    public String getExternalQueueUrl() { return externalQueueUrl; }
    public void setExternalQueueUrl(String externalQueueUrl) { this.externalQueueUrl = externalQueueUrl; }
    public String getRulesMarkdown() { return rulesMarkdown; }
    public void setRulesMarkdown(String rulesMarkdown) { this.rulesMarkdown = rulesMarkdown; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
