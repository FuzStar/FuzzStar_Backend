package com.fuzstar.backend.engagement.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "social_cards", autoResultMap = true)
public class SocialCard {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String headline;
    private String region;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> speciesTags;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> interestTags;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> frequentConventions;
    private String externalContactHint;
    private Boolean mutualOnlyContact;
    private OffsetDateTime expiresAt;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getHeadline() { return headline; }
    public void setHeadline(String headline) { this.headline = headline; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region; }
    public List<String> getSpeciesTags() { return speciesTags; }
    public void setSpeciesTags(List<String> speciesTags) { this.speciesTags = speciesTags; }
    public List<String> getInterestTags() { return interestTags; }
    public void setInterestTags(List<String> interestTags) { this.interestTags = interestTags; }
    public List<String> getFrequentConventions() { return frequentConventions; }
    public void setFrequentConventions(List<String> frequentConventions) { this.frequentConventions = frequentConventions; }
    public String getExternalContactHint() { return externalContactHint; }
    public void setExternalContactHint(String externalContactHint) { this.externalContactHint = externalContactHint; }
    public Boolean getMutualOnlyContact() { return mutualOnlyContact; }
    public void setMutualOnlyContact(Boolean mutualOnlyContact) { this.mutualOnlyContact = mutualOnlyContact; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(OffsetDateTime expiresAt) { this.expiresAt = expiresAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
