package com.fuzstar.backend.forum.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("forum_post_revisions")
public class ForumPostRevision {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long postId;
    private Integer revisionNumber;
    private Long editorUserId;
    private String previousContentMd;
    private String newContentMd;
    private String editReason;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getPostId() { return postId; }
    public void setPostId(Long postId) { this.postId = postId; }
    public Integer getRevisionNumber() { return revisionNumber; }
    public void setRevisionNumber(Integer revisionNumber) { this.revisionNumber = revisionNumber; }
    public Long getEditorUserId() { return editorUserId; }
    public void setEditorUserId(Long editorUserId) { this.editorUserId = editorUserId; }
    public String getPreviousContentMd() { return previousContentMd; }
    public void setPreviousContentMd(String previousContentMd) { this.previousContentMd = previousContentMd; }
    public String getNewContentMd() { return newContentMd; }
    public void setNewContentMd(String newContentMd) { this.newContentMd = newContentMd; }
    public String getEditReason() { return editReason; }
    public void setEditReason(String editReason) { this.editReason = editReason; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
