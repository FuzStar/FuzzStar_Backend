package com.fuzstar.backend.search.synonym.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "search_synonyms", autoResultMap = true)
public class SearchSynonym {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String canonicalTerm;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> aliases;
    private String category;
    private Boolean enabled;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCanonicalTerm() { return canonicalTerm; }
    public void setCanonicalTerm(String canonicalTerm) { this.canonicalTerm = canonicalTerm; }
    public List<String> getAliases() { return aliases; }
    public void setAliases(List<String> aliases) { this.aliases = aliases; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
