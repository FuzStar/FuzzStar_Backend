package com.fuzstar.backend.engagement.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("fursuit_wip_steps")
public class FursuitWipStep {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long fursuitId;
    private Long makerId;
    private String stage;
    private String note;
    private Long mediaId;
    private Long createdBy;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFursuitId() { return fursuitId; }
    public void setFursuitId(Long fursuitId) { this.fursuitId = fursuitId; }
    public Long getMakerId() { return makerId; }
    public void setMakerId(Long makerId) { this.makerId = makerId; }
    public String getStage() { return stage; }
    public void setStage(String stage) { this.stage = stage; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public Long getMediaId() { return mediaId; }
    public void setMediaId(Long mediaId) { this.mediaId = mediaId; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
