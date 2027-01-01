package com.fuzstar.backend.fursona.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fuzstar.backend.common.mybatis.JsonbStringTypeHandler;
import com.fuzstar.backend.common.mybatis.StringArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

@TableName(value = "fursonas", autoResultMap = true)
public class Fursona {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long ownerUserId;
    private String name;
    private String species;
    private String subSpecies;
    private String genderLabel;
    private String tagline;
    private String loreMarkdown;
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String colorPalette;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private List<String> tags;
    private String visibility;
    private String watermarkPolicy;
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String designerCredit;
    private Integer currentVersion;
    private Boolean allowRetransfer;
    private Boolean nonCommercialOnly;
    private String derivativePolicy;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private OffsetDateTime deletedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(Long ownerUserId) { this.ownerUserId = ownerUserId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSpecies() { return species; }
    public void setSpecies(String species) { this.species = species; }
    public String getSubSpecies() { return subSpecies; }
    public void setSubSpecies(String subSpecies) { this.subSpecies = subSpecies; }
    public String getGenderLabel() { return genderLabel; }
    public void setGenderLabel(String genderLabel) { this.genderLabel = genderLabel; }
    public String getTagline() { return tagline; }
    public void setTagline(String tagline) { this.tagline = tagline; }
    public String getLoreMarkdown() { return loreMarkdown; }
    public void setLoreMarkdown(String loreMarkdown) { this.loreMarkdown = loreMarkdown; }
    public String getColorPalette() { return colorPalette; }
    public void setColorPalette(String colorPalette) { this.colorPalette = colorPalette; }
    public List<String> getTags() { return tags; }
    public void setTags(List<String> tags) { this.tags = tags; }
    public String getVisibility() { return visibility; }
    public void setVisibility(String visibility) { this.visibility = visibility; }
    public String getWatermarkPolicy() { return watermarkPolicy; }
    public void setWatermarkPolicy(String watermarkPolicy) { this.watermarkPolicy = watermarkPolicy; }
    public String getDesignerCredit() { return designerCredit; }
    public void setDesignerCredit(String designerCredit) { this.designerCredit = designerCredit; }
    public Integer getCurrentVersion() { return currentVersion; }
    public void setCurrentVersion(Integer currentVersion) { this.currentVersion = currentVersion; }
    public Boolean getAllowRetransfer() { return allowRetransfer; }
    public void setAllowRetransfer(Boolean allowRetransfer) { this.allowRetransfer = allowRetransfer; }
    public Boolean getNonCommercialOnly() { return nonCommercialOnly; }
    public void setNonCommercialOnly(Boolean nonCommercialOnly) { this.nonCommercialOnly = nonCommercialOnly; }
    public String getDerivativePolicy() { return derivativePolicy; }
    public void setDerivativePolicy(String derivativePolicy) { this.derivativePolicy = derivativePolicy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public OffsetDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(OffsetDateTime deletedAt) { this.deletedAt = deletedAt; }
}
