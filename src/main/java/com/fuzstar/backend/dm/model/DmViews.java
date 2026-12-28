package com.fuzstar.backend.dm.model;

import java.time.OffsetDateTime;

public final class DmViews {

    private DmViews() {
    }

    public record ConversationView(
            Long id,
            String state,
            Long otherUserId,
            boolean sentByMe,
            String unlockedReason,
            String preview,
            long unreadCount,
            OffsetDateTime lastMessageAt,
            OffsetDateTime createdAt
    ) {
    }

    public record MessageView(
            Long id,
            Long conversationId,
            Long senderId,
            String kind,
            String body,
            String status,
            OffsetDateTime readAt,
            OffsetDateTime createdAt
    ) {
    }
}
