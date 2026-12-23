package com.fuzstar.backend.ecosystem.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "fursona_color_palettes", autoResultMap = true)
public class FursonaColorPalette {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long fursonaId;
    private String name;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> hexColors;
    private Long sourceMediaId;
    private Long createdBy;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFursonaId() { return fursonaId; }
    public void setFursonaId(Long fursonaId) { this.fursonaId = fursonaId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public List<String> getHexColors() { return hexColors; }
    public void setHexColors(List<String> hexColors) { this.hexColors = hexColors; }
    public Long getSourceMediaId() { return sourceMediaId; }
    public void setSourceMediaId(Long sourceMediaId) { this.sourceMediaId = sourceMediaId; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
