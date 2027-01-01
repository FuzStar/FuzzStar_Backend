package com.fuzstar.backend.map.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;

public final class FriendPlazaDtos {

    private FriendPlazaDtos() {}

    public record FriendCard(
            Long userId,
            String username,
            String nickname,
            Long avatarMediaId,
            String countryCode,
            String provinceCode,
            String cityCode,
            String primaryFursonaName,
            String primaryFursonaSpecies,
            String mapTagline,
            List<String> mapTags,
            List<String> interestTags,
            OffsetDateTime bumpedAt,
            int matchScore,
            List<String> matchReasons
    ) {}

    public record FriendPlazaPage(
            int page,
            int size,
            boolean hasMore,
            String sort,
            List<FriendCard> items
    ) {}

    public record FriendMatchResponse(
            int count,
            List<FriendCard> items
    ) {}

    public record BumpCardResponse(
            boolean bumped,
            OffsetDateTime bumpedAt,
            OffsetDateTime nextBumpAvailableAt
    ) {}

    public record AdminMapTakedownRequest(
            @Size(max = 300)
            String reason,
            @Min(0) @Max(3650)
            int suspendDays
    ) {}

    public record AdminMapTakedownResponse(
            Long userId,
            boolean showOnUserMap,
            OffsetDateTime suspendedUntil,
            String reason
    ) {}
}
