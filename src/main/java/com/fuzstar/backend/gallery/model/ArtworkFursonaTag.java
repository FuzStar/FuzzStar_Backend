package com.fuzstar.backend.gallery.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("artwork_fursona_tags")
public class ArtworkFursonaTag {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long artworkId;
    private Long fursonaId;
    private Long fursuitId;
    private Long taggedByUserId;
    private String claimStatus; // APPROVED, PENDING, REJECTED
    private OffsetDateTime reviewedAt;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getArtworkId() { return artworkId; }
    public void setArtworkId(Long artworkId) { this.artworkId = artworkId; }
    public Long getFursonaId() { return fursonaId; }
    public void setFursonaId(Long fursonaId) { this.fursonaId = fursonaId; }
    public Long getFursuitId() { return fursuitId; }
    public void setFursuitId(Long fursuitId) { this.fursuitId = fursuitId; }
    public Long getTaggedByUserId() { return taggedByUserId; }
    public void setTaggedByUserId(Long taggedByUserId) { this.taggedByUserId = taggedByUserId; }
    public String getClaimStatus() { return claimStatus; }
    public void setClaimStatus(String claimStatus) { this.claimStatus = claimStatus; }
    public OffsetDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(OffsetDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
