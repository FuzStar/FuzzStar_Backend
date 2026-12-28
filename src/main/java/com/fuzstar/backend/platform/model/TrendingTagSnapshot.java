package com.fuzstar.backend.platform.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("trending_tag_snapshots")
public class TrendingTagSnapshot {
    @TableId(type = IdType.INPUT)
    private String tag;
    private Long artworkCount;
    private OffsetDateTime computedAt;

    public String getTag() { return tag; }
    public void setTag(String tag) { this.tag = tag; }
    public Long getArtworkCount() { return artworkCount; }
    public void setArtworkCount(Long artworkCount) { this.artworkCount = artworkCount; }
    public OffsetDateTime getComputedAt() { return computedAt; }
    public void setComputedAt(OffsetDateTime computedAt) { this.computedAt = computedAt; }
}
