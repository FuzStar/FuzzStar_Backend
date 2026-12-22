package com.fuzstar.backend.fursona.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("fursona_images")
public class FursonaImage {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long fursonaId;
    private Long mediaId;
    private String imageRole; // REFERENCE_SHEET, ALT_VIEW, DETAIL, OUTFIT
    private String caption;
    private Integer sortOrder;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFursonaId() { return fursonaId; }
    public void setFursonaId(Long fursonaId) { this.fursonaId = fursonaId; }
    public Long getMediaId() { return mediaId; }
    public void setMediaId(Long mediaId) { this.mediaId = mediaId; }
    public String getImageRole() { return imageRole; }
    public void setImageRole(String imageRole) { this.imageRole = imageRole; }
    public String getCaption() { return caption; }
    public void setCaption(String caption) { this.caption = caption; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
