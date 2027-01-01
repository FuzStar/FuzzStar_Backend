package com.fuzstar.backend.risk.reputation.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("reporter_credibility")
public class ReporterCredibility {
    @TableId(value = "user_id", type = IdType.INPUT)
    private Long userId;
    private Integer validReports;
    private Integer falseReports;
    private Double weight;
    private OffsetDateTime mutedUntil;
    private OffsetDateTime updatedAt;

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Integer getValidReports() { return validReports; }
    public void setValidReports(Integer validReports) { this.validReports = validReports; }
    public Integer getFalseReports() { return falseReports; }
    public void setFalseReports(Integer falseReports) { this.falseReports = falseReports; }
    public Double getWeight() { return weight; }
    public void setWeight(Double weight) { this.weight = weight; }
    public OffsetDateTime getMutedUntil() { return mutedUntil; }
    public void setMutedUntil(OffsetDateTime mutedUntil) { this.mutedUntil = mutedUntil; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
