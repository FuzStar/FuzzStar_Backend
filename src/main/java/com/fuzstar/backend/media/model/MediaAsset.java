package com.fuzstar.backend.media.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("media_assets")
public class MediaAsset {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long ownerUserId;
    private String bucket;
    private String originalKey;
    private String displayKey;
    private String thumbKey;
    private String mimeType;
    private Integer width;
    private Integer height;
    private Long sizeBytes;
    private String sha256;
    private String dhash;
    private Boolean exifStripped;
    private Boolean watermarkApplied;
    private String watermarkText;
    private String moderationStatus;
    private OffsetDateTime createdAt;
    private OffsetDateTime deletedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
    public String getBucket() { return bucket; }
    public void setBucket(String bucket) { this.bucket = bucket; }
    public String getOriginalKey() { return originalKey; }
    public void setOriginalKey(String originalKey) { this.originalKey = originalKey; }
    public String getDisplayKey() { return displayKey; }
    public void setDisplayKey(String displayKey) { this.displayKey = displayKey; }
    public String getThumbKey() { return thumbKey; }
    public void setThumbKey(String thumbKey) { this.thumbKey = thumbKey; }
    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }
    public Integer getWidth() { return width; }
    public void setWidth(Integer width) { this.width = width; }
    public Integer getHeight() { return height; }
    public void setHeight(Integer height) { this.height = height; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public String getSha256() { return sha256; }
    public void setSha256(String sha256) { this.sha256 = sha256; }
    public String getDhash() { return dhash; }
    public void setDhash(String dhash) { this.dhash = dhash; }
    public Boolean getExifStripped() { return exifStripped; }
    public void setExifStripped(Boolean exifStripped) { this.exifStripped = exifStripped; }
    public Boolean getWatermarkApplied() { return watermarkApplied; }
    public void setWatermarkApplied(Boolean watermarkApplied) { this.watermarkApplied = watermarkApplied; }
    public String getWatermarkText() { return watermarkText; }
    public void setWatermarkText(String watermarkText) { this.watermarkText = watermarkText; }
    public String getModerationStatus() { return moderationStatus; }
    public void setModerationStatus(String moderationStatus) { this.moderationStatus = moderationStatus; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(OffsetDateTime deletedAt) { this.deletedAt = deletedAt; }
}
