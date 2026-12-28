package com.fuzstar.backend.forum.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("forum_posts")
public class ForumPost {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long topicId;
    private Integer postNumber;
    private Long authorUserId;
    private Boolean isAnonymous;
    private String anonymousAlias;
    private String contentFormat;
    private String contentMd;
    private String contentHtml;
    private Integer replyToPostNumber;
    private String quoteExcerpt;
    private Integer likeCount;
    private Boolean isWikiEditable;
    private String moderationStatus;
    private Integer editCount;
    private Long lastEditedBy;
    private OffsetDateTime lastEditedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private OffsetDateTime deletedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTopicId() { return topicId; }
    public void setTopicId(Long topicId) { this.topicId = topicId; }
    public Integer getPostNumber() { return postNumber; }
    public void setPostNumber(Integer postNumber) { this.postNumber = postNumber; }
    public Long getAuthorUserId() { return authorUserId; }
    public void setAuthorUserId(Long authorUserId) { this.authorUserId = authorUserId; }
    public Boolean getIsAnonymous() { return isAnonymous; }
    public void setIsAnonymous(Boolean isAnonymous) { this.isAnonymous = isAnonymous; }
    public String getAnonymousAlias() { return anonymousAlias; }
    public void setAnonymousAlias(String anonymousAlias) { this.anonymousAlias = anonymousAlias; }
    public String getContentFormat() { return contentFormat; }
    public void setContentFormat(String contentFormat) { this.contentFormat = contentFormat; }
    public String getContentMd() { return contentMd; }
    public void setContentMd(String contentMd) { this.contentMd = contentMd; }
    public String getContentHtml() { return contentHtml; }
    public void setContentHtml(String contentHtml) { this.contentHtml = contentHtml; }
    public Integer getReplyToPostNumber() { return replyToPostNumber; }
    public void setReplyToPostNumber(Integer replyToPostNumber) { this.replyToPostNumber = replyToPostNumber; }
    public String getQuoteExcerpt() { return quoteExcerpt; }
    public void setQuoteExcerpt(String quoteExcerpt) { this.quoteExcerpt = quoteExcerpt; }
    public Integer getLikeCount() { return likeCount; }
    public void setLikeCount(Integer likeCount) { this.likeCount = likeCount; }
    public Boolean getIsWikiEditable() { return isWikiEditable; }
    public void setIsWikiEditable(Boolean isWikiEditable) { this.isWikiEditable = isWikiEditable; }
    public String getModerationStatus() { return moderationStatus; }
    public void setModerationStatus(String moderationStatus) { this.moderationStatus = moderationStatus; }
    public Integer getEditCount() { return editCount; }
    public void setEditCount(Integer editCount) { this.editCount = editCount; }
    public Long getLastEditedBy() { return lastEditedBy; }
    public void setLastEditedBy(Long lastEditedBy) { this.lastEditedBy = lastEditedBy; }
    public OffsetDateTime getLastEditedAt() { return lastEditedAt; }
    public void setLastEditedAt(OffsetDateTime lastEditedAt) { this.lastEditedAt = lastEditedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public OffsetDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(OffsetDateTime deletedAt) { this.deletedAt = deletedAt; }
}
