package com.fuzstar.backend.identity.memorial.phase2.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("memorial_tributes")
public class MemorialTribute {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long memorialUserId;
    private Long authorId;
    private String tributeType;
    private String content;
    private String status;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getMemorialUserId() { return memorialUserId; }
    public void setMemorialUserId(Long memorialUserId) { this.memorialUserId = memorialUserId; }
    public Long getAuthorId() { return authorId; }
    public void setAuthorId(Long authorId) { this.authorId = authorId; }
    public String getTributeType() { return tributeType; }
    public void setTributeType(String tributeType) { this.tributeType = tributeType; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
