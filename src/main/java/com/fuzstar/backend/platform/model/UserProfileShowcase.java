package com.fuzstar.backend.platform.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.LongArrayTypeHandler;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "user_profile_showcases", autoResultMap = true)
public class UserProfileShowcase {
    @TableId(type = IdType.INPUT)
    private Long userId;
    private Long featuredFursonaId;
    @TableField(typeHandler = LongArrayTypeHandler.class)
    private List<Long> pinnedArtworkIds;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> pinnedBadgeCodes;
    private Long bannerMediaId;
    private String themeAccentHex;
    private OffsetDateTime updatedAt;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Long getFeaturedFursonaId() { return featuredFursonaId; }
    public void setFeaturedFursonaId(Long featuredFursonaId) { this.featuredFursonaId = featuredFursonaId; }
    public List<Long> getPinnedArtworkIds() { return pinnedArtworkIds; }
    public void setPinnedArtworkIds(List<Long> pinnedArtworkIds) { this.pinnedArtworkIds = pinnedArtworkIds; }
    public List<String> getPinnedBadgeCodes() { return pinnedBadgeCodes; }
    public void setPinnedBadgeCodes(List<String> pinnedBadgeCodes) { this.pinnedBadgeCodes = pinnedBadgeCodes; }
    public Long getBannerMediaId() { return bannerMediaId; }
    public void setBannerMediaId(Long bannerMediaId) { this.bannerMediaId = bannerMediaId; }
    public String getThemeAccentHex() { return themeAccentHex; }
    public void setThemeAccentHex(String themeAccentHex) { this.themeAccentHex = themeAccentHex; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
