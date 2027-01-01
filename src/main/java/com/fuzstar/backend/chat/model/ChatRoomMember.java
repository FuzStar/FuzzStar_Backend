package com.fuzstar.backend.chat.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.OffsetDateTime;

@TableName("chat_room_members")
public class ChatRoomMember {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long roomId;
    private Long userId;
    private String role;
    private OffsetDateTime mutedUntil;
    private Long lastReadMsgId;
    private OffsetDateTime joinedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getRoomId() { return roomId; }
    public void setRoomId(Long roomId) { this.roomId = roomId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public OffsetDateTime getMutedUntil() { return mutedUntil; }
    public void setMutedUntil(OffsetDateTime mutedUntil) { this.mutedUntil = mutedUntil; }
    public Long getLastReadMsgId() { return lastReadMsgId; }
    public void setLastReadMsgId(Long lastReadMsgId) { this.lastReadMsgId = lastReadMsgId; }
    public OffsetDateTime getJoinedAt() { return joinedAt; }
    public void setJoinedAt(OffsetDateTime joinedAt) { this.joinedAt = joinedAt; }
}
