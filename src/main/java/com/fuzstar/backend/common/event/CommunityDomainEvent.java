package com.fuzstar.backend.common.event;

import java.util.Map;

public record CommunityDomainEvent(
        String eventType,
        Long actorUserId,
        String targetType,
        String targetId,
        Map<String, Object> payload
) {}
