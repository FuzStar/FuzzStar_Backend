package com.fuzstar.backend.growth.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("user_point_ledger")
public class UserPointLedger {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String actionCode;
    private Long xpDelta;
    private Long pointsDelta;
    private String refType;
    private String refId;
    private String note;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getActionCode() { return actionCode; }
    public void setActionCode(String actionCode) { this.actionCode = actionCode; }
    public Long getXpDelta() { return xpDelta; }
    public void setXpDelta(Long xpDelta) { this.xpDelta = xpDelta; }
    public Long getPointsDelta() { return pointsDelta; }
    public void setPointsDelta(Long pointsDelta) { this.pointsDelta = pointsDelta; }
    public String getRefType() { return refType; }
    public void setRefType(String refType) { this.refType = refType; }
    public String getRefId() { return refId; }
    public void setRefId(String refId) { this.refId = refId; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
