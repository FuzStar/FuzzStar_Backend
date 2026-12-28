package com.fuzstar.backend.forum.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "forum_boards", autoResultMap = true)
public class ForumBoard {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long parentId;
    private String slug;
    private String name;
    private String description;
    private String iconKey;
    private Integer sortOrder;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> prefixes;
    private Integer minTrustLevel;
    private Boolean allowAnonymous;
    private Boolean allowPolls;
    private Boolean allowWiki;
    private Boolean allowSolved;
    private Integer defaultSlowModeSeconds;
    private Boolean isArchived;
    private Integer topicCount;
    private Integer postCount;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getParentId() { return parentId; }
    public void setParentId(Long parentId) { this.parentId = parentId; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getIconKey() { return iconKey; }
    public void setIconKey(String iconKey) { this.iconKey = iconKey; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public List<String> getPrefixes() { return prefixes; }
    public void setPrefixes(List<String> prefixes) { this.prefixes = prefixes; }
    public Integer getMinTrustLevel() { return minTrustLevel; }
    public void setMinTrustLevel(Integer minTrustLevel) { this.minTrustLevel = minTrustLevel; }
    public Boolean getAllowAnonymous() { return allowAnonymous; }
    public void setAllowAnonymous(Boolean allowAnonymous) { this.allowAnonymous = allowAnonymous; }
    public Boolean getAllowPolls() { return allowPolls; }
    public void setAllowPolls(Boolean allowPolls) { this.allowPolls = allowPolls; }
    public Boolean getAllowWiki() { return allowWiki; }
    public void setAllowWiki(Boolean allowWiki) { this.allowWiki = allowWiki; }
    public Boolean getAllowSolved() { return allowSolved; }
    public void setAllowSolved(Boolean allowSolved) { this.allowSolved = allowSolved; }
    public Integer getDefaultSlowModeSeconds() { return defaultSlowModeSeconds; }
    public void setDefaultSlowModeSeconds(Integer defaultSlowModeSeconds) { this.defaultSlowModeSeconds = defaultSlowModeSeconds; }
    public Boolean getIsArchived() { return isArchived; }
    public void setIsArchived(Boolean isArchived) { this.isArchived = isArchived; }
    public Integer getTopicCount() { return topicCount; }
    public void setTopicCount(Integer topicCount) { this.topicCount = topicCount; }
    public Integer getPostCount() { return postCount; }
    public void setPostCount(Integer postCount) { this.postCount = postCount; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
