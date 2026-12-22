package com.fuzstar.backend.gallery.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.JsonbStringTypeHandler;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "artworks", autoResultMap = true)
public class Artwork {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long authorUserId;
    private String kind; // ARTWORK, FURSUIT_PHOTO, CON_PHOTO, REFERENCE_UPDATE
    private String title;
    private String description;
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String creatorCredits; // [{role, userId?, displayName}]
    private Boolean isHumanCreatedDeclared;
    private Long conventionId;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> tags;
    private String visibility;
    private String moderationStatus;
    private Integer likeCount;
    private Integer bookmarkCount;
    private Integer commentCount;
    private String publishStatus; // DRAFT, SCHEDULED, PUBLISHED
    private OffsetDateTime scheduledPublishAt;
    private String licenseCode;
    private Boolean noAiTraining;
    private Boolean commentsDisabled;
    private Long pinnedCommentId;
    private OffsetDateTime publishedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private OffsetDateTime deletedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getAuthorUserId() { return authorUserId; }
    public void setAuthorUserId(Long authorUserId) { this.authorUserId = authorUserId; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getCreatorCredits() { return creatorCredits; }
    public void setCreatorCredits(String creatorCredits) { this.creatorCredits = creatorCredits; }
    public Boolean getIsHumanCreatedDeclared() { return isHumanCreatedDeclared; }
    public void setIsHumanCreatedDeclared(Boolean isHumanCreatedDeclared) { this.isHumanCreatedDeclared = isHumanCreatedDeclared; }
    public Long getConventionId() { return conventionId; }
    public void setConventionId(Long conventionId) { this.conventionId = conventionId; }
    public List<String> getTags() { return tags; }
    public void setTags(List<String> tags) { this.tags = tags; }
    public String getVisibility() { return visibility; }
    public void setVisibility(String visibility) { this.visibility = visibility; }
    public String getModerationStatus() { return moderationStatus; }
    public void setModerationStatus(String moderationStatus) { this.moderationStatus = moderationStatus; }
    public Integer getLikeCount() { return likeCount; }
    public void setLikeCount(Integer likeCount) { this.likeCount = likeCount; }
    public Integer getBookmarkCount() { return bookmarkCount; }
    public void setBookmarkCount(Integer bookmarkCount) { this.bookmarkCount = bookmarkCount; }
    public Integer getCommentCount() { return commentCount; }
    public void setCommentCount(Integer commentCount) { this.commentCount = commentCount; }
    public String getPublishStatus() { return publishStatus; }
    public void setPublishStatus(String publishStatus) { this.publishStatus = publishStatus; }
    public OffsetDateTime getScheduledPublishAt() { return scheduledPublishAt; }
    public void setScheduledPublishAt(OffsetDateTime scheduledPublishAt) { this.scheduledPublishAt = scheduledPublishAt; }
    public String getLicenseCode() { return licenseCode; }
    public void setLicenseCode(String licenseCode) { this.licenseCode = licenseCode; }
    public Boolean getNoAiTraining() { return noAiTraining; }
    public void setNoAiTraining(Boolean noAiTraining) { this.noAiTraining = noAiTraining; }
    public Boolean getCommentsDisabled() { return commentsDisabled; }
    public void setCommentsDisabled(Boolean commentsDisabled) { this.commentsDisabled = commentsDisabled; }
    public Long getPinnedCommentId() { return pinnedCommentId; }
    public void setPinnedCommentId(Long pinnedCommentId) { this.pinnedCommentId = pinnedCommentId; }
    public OffsetDateTime getPublishedAt() { return publishedAt; }
    public void setPublishedAt(OffsetDateTime publishedAt) { this.publishedAt = publishedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public OffsetDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(OffsetDateTime deletedAt) { this.deletedAt = deletedAt; }
}
