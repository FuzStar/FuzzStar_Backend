package com.fuzstar.backend.engagement.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("convention_photo_spots")
public class ConventionPhotoSpot {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long conventionId;
    private String title;
    private String locationHint;
    private String lightingNote;
    private Long createdBy;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getConventionId() { return conventionId; }
    public void setConventionId(Long conventionId) { this.conventionId = conventionId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getLocationHint() { return locationHint; }
    public void setLocationHint(String locationHint) { this.locationHint = locationHint; }
    public String getLightingNote() { return lightingNote; }
    public void setLightingNote(String lightingNote) { this.lightingNote = lightingNote; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
