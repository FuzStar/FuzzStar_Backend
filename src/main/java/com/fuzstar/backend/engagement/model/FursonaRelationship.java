package com.fuzstar.backend.engagement.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("fursona_relationships")
public class FursonaRelationship {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long sourceFursonaId;
    private Long targetFursonaId;
    private String relationType;
    private String note;
    private String status;
    private Long requestedBy;
    private Long respondedBy;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getSourceFursonaId() { return sourceFursonaId; }
    public void setSourceFursonaId(Long sourceFursonaId) { this.sourceFursonaId = sourceFursonaId; }
    public Long getTargetFursonaId() { return targetFursonaId; }
    public void setTargetFursonaId(Long targetFursonaId) { this.targetFursonaId = targetFursonaId; }
    public String getRelationType() { return relationType; }
    public void setRelationType(String relationType) { this.relationType = relationType; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getRequestedBy() { return requestedBy; }
    public void setRequestedBy(Long requestedBy) { this.requestedBy = requestedBy; }
    public Long getRespondedBy() { return respondedBy; }
    public void setRespondedBy(Long respondedBy) { this.respondedBy = respondedBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
