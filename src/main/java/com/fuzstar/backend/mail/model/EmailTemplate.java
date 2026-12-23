package com.fuzstar.backend.mail.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("email_templates")
public class EmailTemplate {
    @TableId(type = IdType.INPUT)
    private String templateCode;
    private String name;
    private String subjectTemplate;
    private String htmlTemplate;
    private String textTemplate;
    private String variablesHint;
    private Boolean enabled;
    private Long updatedBy;
    private OffsetDateTime updatedAt;

    public String getTemplateCode() { return templateCode; }
    public void setTemplateCode(String templateCode) { this.templateCode = templateCode; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSubjectTemplate() { return subjectTemplate; }
    public void setSubjectTemplate(String subjectTemplate) { this.subjectTemplate = subjectTemplate; }
    public String getHtmlTemplate() { return htmlTemplate; }
    public void setHtmlTemplate(String htmlTemplate) { this.htmlTemplate = htmlTemplate; }
    public String getTextTemplate() { return textTemplate; }
    public void setTextTemplate(String textTemplate) { this.textTemplate = textTemplate; }
    public String getVariablesHint() { return variablesHint; }
    public void setVariablesHint(String variablesHint) { this.variablesHint = variablesHint; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long updatedBy) { this.updatedBy = updatedBy; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
