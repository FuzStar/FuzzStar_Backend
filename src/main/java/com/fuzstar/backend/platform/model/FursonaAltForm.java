package com.fuzstar.backend.platform.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("fursona_alt_forms")
public class FursonaAltForm {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long fursonaId;
    private String formName;
    private String description;
    private Long refMediaId;
    private Integer sortOrder;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFursonaId() { return fursonaId; }
    public void setFursonaId(Long fursonaId) { this.fursonaId = fursonaId; }
    public String getFormName() { return formName; }
    public void setFormName(String formName) { this.formName = formName; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Long getRefMediaId() { return refMediaId; }
    public void setRefMediaId(Long refMediaId) { this.refMediaId = refMediaId; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
