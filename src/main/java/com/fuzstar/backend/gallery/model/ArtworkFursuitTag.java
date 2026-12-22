package com.fuzstar.backend.gallery.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("artwork_fursuit_tags")
public class ArtworkFursuitTag {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long artworkId;
    private Long fursuitId;
    private Long taggedByUserId;
    private String claimStatus; // PENDING, APPROVED, REJECTED
    private OffsetDateTime createdAt;
    private OffsetDateTime reviewedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getArtworkId() { return artworkId; }
    public void setArtworkId(Long artworkId) { this.artworkId = artworkId; }
    public Long getFursuitId() { return fursuitId; }
    public void setFursuitId(Long fursuitId) { this.fursuitId = fursuitId; }
    public Long getTaggedByUserId() { return taggedByUserId; }
    public void setTaggedByUserId(Long taggedByUserId) { this.taggedByUserId = taggedByUserId; }
    public String getClaimStatus() { return claimStatus; }
    public void setClaimStatus(String claimStatus) { this.claimStatus = claimStatus; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(OffsetDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
}
