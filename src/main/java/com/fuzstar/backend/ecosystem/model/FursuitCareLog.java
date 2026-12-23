package com.fuzstar.backend.ecosystem.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("fursuit_care_logs")
public class FursuitCareLog {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long fursuitId;
    private String careType;
    private String notes;
    private String storageSpec;
    private OffsetDateTime performedAt;
    private OffsetDateTime nextDueAt;
    private Long createdBy;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFursuitId() { return fursuitId; }
    public void setFursuitId(Long fursuitId) { this.fursuitId = fursuitId; }
    public String getCareType() { return careType; }
    public void setCareType(String careType) { this.careType = careType; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public String getStorageSpec() { return storageSpec; }
    public void setStorageSpec(String storageSpec) { this.storageSpec = storageSpec; }
    public OffsetDateTime getPerformedAt() { return performedAt; }
    public void setPerformedAt(OffsetDateTime performedAt) { this.performedAt = performedAt; }
    public OffsetDateTime getNextDueAt() { return nextDueAt; }
    public void setNextDueAt(OffsetDateTime nextDueAt) { this.nextDueAt = nextDueAt; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
