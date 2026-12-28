package com.fuzstar.backend.forum.model;

import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("forum_post_reactions")
public class ForumPostReaction {
    private Long postId;
    private Long userId;
    private String reactionCode;
    private OffsetDateTime createdAt;

    public Long getPostId() { return postId; }
    public void setPostId(Long postId) { this.postId = postId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getReactionCode() { return reactionCode; }
    public void setReactionCode(String reactionCode) { this.reactionCode = reactionCode; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
