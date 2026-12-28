package com.fuzstar.backend.creator.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("convention_photo_claims")
public class ConventionPhotoClaim {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long artworkId;
    private Long conventionId;
    private Long photographerUserId;
    private Long claimerUserId;
    private Long fursonaId;
    private Long fursuitId;
    private String spotLabel;
    private String status;
    private OffsetDateTime createdAt;
    private OffsetDateTime reviewedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getArtworkId() { return artworkId; }
    public void setArtworkId(Long artworkId) { this.artworkId = artworkId; }
    public Long getConventionId() { return conventionId; }
    public void setConventionId(Long conventionId) { this.conventionId = conventionId; }
    public Long getPhotographerUserId() { return photographerUserId; }
    public void setPhotographerUserId(Long photographerUserId) { this.photographerUserId = photographerUserId; }
    public Long getClaimerUserId() { return claimerUserId; }
    public void setClaimerUserId(Long claimerUserId) { this.claimerUserId = claimerUserId; }
    public Long getFursonaId() { return fursonaId; }
    public void setFursonaId(Long fursonaId) { this.fursonaId = fursonaId; }
    public Long getFursuitId() { return fursuitId; }
    public void setFursuitId(Long fursuitId) { this.fursuitId = fursuitId; }
    public String getSpotLabel() { return spotLabel; }
    public void setSpotLabel(String spotLabel) { this.spotLabel = spotLabel; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(OffsetDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
}
