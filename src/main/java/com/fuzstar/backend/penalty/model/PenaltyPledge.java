package com.fuzstar.backend.penalty.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("penalty_pledges")
public class PenaltyPledge {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long penaltyId;
    private Long userId;
    private String pledgeVersion;
    private String pledgeContentSnapshot;
    private String signedText;
    private String ipHash;
    private OffsetDateTime signedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getPenaltyId() { return penaltyId; }
    public void setPenaltyId(Long penaltyId) { this.penaltyId = penaltyId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getPledgeVersion() { return pledgeVersion; }
    public void setPledgeVersion(String pledgeVersion) { this.pledgeVersion = pledgeVersion; }
    public String getPledgeContentSnapshot() { return pledgeContentSnapshot; }
    public void setPledgeContentSnapshot(String pledgeContentSnapshot) { this.pledgeContentSnapshot = pledgeContentSnapshot; }
    public String getSignedText() { return signedText; }
    public void setSignedText(String signedText) { this.signedText = signedText; }
    public String getIpHash() { return ipHash; }
    public void setIpHash(String ipHash) { this.ipHash = ipHash; }
    public OffsetDateTime getSignedAt() { return signedAt; }
    public void setSignedAt(OffsetDateTime signedAt) { this.signedAt = signedAt; }
}
