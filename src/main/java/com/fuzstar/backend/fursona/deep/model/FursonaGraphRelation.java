package com.fuzstar.backend.fursona.deep.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("fursona_graph_relations")
public class FursonaGraphRelation {
    @TableId(type = IdType.INPUT)
    private Long id;
    private Long fursonaId;
    private Long relatedFursonaId;
    private String relationType;
    private String note;
    private Long createdBy;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFursonaId() { return fursonaId; }
    public void setFursonaId(Long fursonaId) { this.fursonaId = fursonaId; }
    public Long getRelatedFursonaId() { return relatedFursonaId; }
    public void setRelatedFursonaId(Long relatedFursonaId) { this.relatedFursonaId = relatedFursonaId; }
    public String getRelationType() { return relationType; }
    public void setRelationType(String relationType) { this.relationType = relationType; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
