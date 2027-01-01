package com.fuzstar.backend.identity.memorial.phase2.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("memorial_featured_items")
public class MemorialFeaturedItem {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long memorialUserId;
    private String itemType;
    private Long itemId;
    private Integer sortOrder;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getMemorialUserId() { return memorialUserId; }
    public void setMemorialUserId(Long memorialUserId) { this.memorialUserId = memorialUserId; }
    public String getItemType() { return itemType; }
    public void setItemType(String itemType) { this.itemType = itemType; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
