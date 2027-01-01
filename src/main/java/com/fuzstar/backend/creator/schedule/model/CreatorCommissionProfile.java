package com.fuzstar.backend.creator.schedule.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.JsonbStringTypeHandler;

import java.time.OffsetDateTime;

@TableName(value = "creator_commission_profiles", autoResultMap = true)
public class CreatorCommissionProfile {
    @TableId(type = IdType.INPUT)
    private Long userId;
    private String roleType;
    private String statusLight;
    private Integer priceMinHint;
    private Integer priceMaxHint;
    private String currencyHint;
    private Integer leadTimeWeeks;
    private String termsUrl;
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String externalLinksJson;
    private String note;
    private OffsetDateTime updatedAt;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getRoleType() { return roleType; }
    public void setRoleType(String roleType) { this.roleType = roleType; }
    public String getStatusLight() { return statusLight; }
    public void setStatusLight(String statusLight) { this.statusLight = statusLight; }
    public Integer getPriceMinHint() { return priceMinHint; }
    public void setPriceMinHint(Integer priceMinHint) { this.priceMinHint = priceMinHint; }
    public Integer getPriceMaxHint() { return priceMaxHint; }
    public void setPriceMaxHint(Integer priceMaxHint) { this.priceMaxHint = priceMaxHint; }
    public String getCurrencyHint() { return currencyHint; }
    public void setCurrencyHint(String currencyHint) { this.currencyHint = currencyHint; }
    public Integer getLeadTimeWeeks() { return leadTimeWeeks; }
    public void setLeadTimeWeeks(Integer leadTimeWeeks) { this.leadTimeWeeks = leadTimeWeeks; }
    public String getTermsUrl() { return termsUrl; }
    public void setTermsUrl(String termsUrl) { this.termsUrl = termsUrl; }
    public String getExternalLinksJson() { return externalLinksJson; }
    public void setExternalLinksJson(String externalLinksJson) { this.externalLinksJson = externalLinksJson; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
