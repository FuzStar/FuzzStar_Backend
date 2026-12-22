package com.fuzstar.backend.community.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("guideline_acks")
public class GuidelineAck {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String guidelineVersion;
    private Long userId;
    private OffsetDateTime ackedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getGuidelineVersion() { return guidelineVersion; }
    public void setGuidelineVersion(String guidelineVersion) { this.guidelineVersion = guidelineVersion; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public OffsetDateTime getAckedAt() { return ackedAt; }
    public void setAckedAt(OffsetDateTime ackedAt) { this.ackedAt = ackedAt; }
}
