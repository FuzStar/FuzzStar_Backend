package com.fuzstar.backend.fursona.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("fursona_relations")
public class FursonaRelation {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long sourceFursonaId;
    private Long targetFursonaId;
    private String relationType; // PARTNER, BEST_FRIEND, SIBLING, RIVAL, SAME_WORLD
    private String description;
    private String status; // PENDING, APPROVED, REJECTED
    private Long createdBy;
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
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
