package com.fuzstar.backend.dm.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("dm_messages")
public class DmMessage {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long conversationId;
    private Long senderId;
    private String kind;
    private String bodyEncrypted;
    private String status;
    private OffsetDateTime readAt;
    private OffsetDateTime recalledAt;
    private String cardType;
    private Long cardRefId;
    private OffsetDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getConversationId() { return conversationId; }
    public void setConversationId(Long conversationId) { this.conversationId = conversationId; }
    public Long getSenderId() { return senderId; }
    public void setSenderId(Long senderId) { this.senderId = senderId; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public String getBodyEncrypted() { return bodyEncrypted; }
    public void setBodyEncrypted(String bodyEncrypted) { this.bodyEncrypted = bodyEncrypted; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getReadAt() { return readAt; }
    public void setReadAt(OffsetDateTime readAt) { this.readAt = readAt; }
    public OffsetDateTime getRecalledAt() { return recalledAt; }
    public void setRecalledAt(OffsetDateTime recalledAt) { this.recalledAt = recalledAt; }
    public String getCardType() { return cardType; }
    public void setCardType(String cardType) { this.cardType = cardType; }
    public Long getCardRefId() { return cardRefId; }
    public void setCardRefId(Long cardRefId) { this.cardRefId = cardRefId; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
