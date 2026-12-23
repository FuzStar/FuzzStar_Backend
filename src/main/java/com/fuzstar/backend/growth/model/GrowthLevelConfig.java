package com.fuzstar.backend.growth.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.JsonbStringTypeHandler;

import java.time.OffsetDateTime;

@TableName(value = "growth_level_configs", autoResultMap = true)
public class GrowthLevelConfig {
    @TableId(type = IdType.INPUT)
    private Integer levelNo;
    private String title;
    private Long minXp;
    private String badgeCode;
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String perksJson;
    private OffsetDateTime updatedAt;

    public Integer getLevelNo() { return levelNo; }
    public void setLevelNo(Integer levelNo) { this.levelNo = levelNo; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public Long getMinXp() { return minXp; }
    public void setMinXp(Long minXp) { this.minXp = minXp; }
    public String getBadgeCode() { return badgeCode; }
    public void setBadgeCode(String badgeCode) { this.badgeCode = badgeCode; }
    public String getPerksJson() { return perksJson; }
    public void setPerksJson(String perksJson) { this.perksJson = perksJson; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
