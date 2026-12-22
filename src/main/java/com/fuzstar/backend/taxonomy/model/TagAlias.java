package com.fuzstar.backend.taxonomy.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("tag_aliases")
public class TagAlias {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String alias;
    private String canonicalTag;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getAlias() { return alias; }
    public void setAlias(String alias) { this.alias = alias; }
    public String getCanonicalTag() { return canonicalTag; }
    public void setCanonicalTag(String canonicalTag) { this.canonicalTag = canonicalTag; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
