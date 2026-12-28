package com.fuzstar.backend.forum.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.JsonbStringTypeHandler;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "forum_topics", autoResultMap = true)
public class ForumTopic {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long boardId;
    private Long authorUserId;
    private Boolean isAnonymous;
    private String anonymousAlias;
    private String title;
    private String prefix;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> tags;
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String embeddedRefsJson;
    private Long pollId;
    private Boolean isPinned;
    private String pinScope; // NONE, BOARD, GLOBAL
    private Boolean isEssence;
    private Boolean isLocked;
    private Boolean isSunk;
    private Boolean isWiki;
    private Integer slowModeSeconds;
    private Long solvedPostId;
    private String moderationStatus;
    private Long viewCount;
    private Integer replyCount;
    private Integer likeCount;
    private Integer lastPostNumber;
    private OffsetDateTime lastRepliedAt;
    private Long lastRepliedBy;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private OffsetDateTime deletedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getBoardId() { return boardId; }
    public void setBoardId(Long boardId) { this.boardId = boardId; }
    public Long getAuthorUserId() { return authorUserId; }
    public void setAuthorUserId(Long authorUserId) { this.authorUserId = authorUserId; }
    public Boolean getIsAnonymous() { return isAnonymous; }
    public void setIsAnonymous(Boolean isAnonymous) { this.isAnonymous = isAnonymous; }
    public String getAnonymousAlias() { return anonymousAlias; }
    public void setAnonymousAlias(String anonymousAlias) { this.anonymousAlias = anonymousAlias; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getPrefix() { return prefix; }
    public void setPrefix(String prefix) { this.prefix = prefix; }
    public List<String> getTags() { return tags; }
    public void setTags(List<String> tags) { this.tags = tags; }
    public String getEmbeddedRefsJson() { return embeddedRefsJson; }
    public void setEmbeddedRefsJson(String embeddedRefsJson) { this.embeddedRefsJson = embeddedRefsJson; }
    public Long getPollId() { return pollId; }
    public void setPollId(Long pollId) { this.pollId = pollId; }
    public Boolean getIsPinned() { return isPinned; }
    public void setIsPinned(Boolean isPinned) { this.isPinned = isPinned; }
    public String getPinScope() { return pinScope; }
    public void setPinScope(String pinScope) { this.pinScope = pinScope; }
    public Boolean getIsEssence() { return isEssence; }
    public void setIsEssence(Boolean isEssence) { this.isEssence = isEssence; }
    public Boolean getIsLocked() { return isLocked; }
    public void setIsLocked(Boolean isLocked) { this.isLocked = isLocked; }
    public Boolean getIsSunk() { return isSunk; }
    public void setIsSunk(Boolean isSunk) { this.isSunk = isSunk; }
    public Boolean getIsWiki() { return isWiki; }
    public void setIsWiki(Boolean isWiki) { this.isWiki = isWiki; }
    public Integer getSlowModeSeconds() { return slowModeSeconds; }
    public void setSlowModeSeconds(Integer slowModeSeconds) { this.slowModeSeconds = slowModeSeconds; }
    public Long getSolvedPostId() { return solvedPostId; }
    public void setSolvedPostId(Long solvedPostId) { this.solvedPostId = solvedPostId; }
    public String getModerationStatus() { return moderationStatus; }
    public void setModerationStatus(String moderationStatus) { this.moderationStatus = moderationStatus; }
    public Long getViewCount() { return viewCount; }
    public void setViewCount(Long viewCount) { this.viewCount = viewCount; }
    public Integer getReplyCount() { return replyCount; }
    public void setReplyCount(Integer replyCount) { this.replyCount = replyCount; }
    public Integer getLikeCount() { return likeCount; }
    public void setLikeCount(Integer likeCount) { this.likeCount = likeCount; }
    public Integer getLastPostNumber() { return lastPostNumber; }
    public void setLastPostNumber(Integer lastPostNumber) { this.lastPostNumber = lastPostNumber; }
    public OffsetDateTime getLastRepliedAt() { return lastRepliedAt; }
    public void setLastRepliedAt(OffsetDateTime lastRepliedAt) { this.lastRepliedAt = lastRepliedAt; }
    public Long getLastRepliedBy() { return lastRepliedBy; }
    public void setLastRepliedBy(Long lastRepliedBy) { this.lastRepliedBy = lastRepliedBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public OffsetDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(OffsetDateTime deletedAt) { this.deletedAt = deletedAt; }
}
