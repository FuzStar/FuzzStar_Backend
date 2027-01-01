package com.fuzstar.backend.map.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

public final class CityMapDtos {

    private CityMapDtos() {}

    public record ConventionMapItem(
            Long id,
            String slug,
            String name,
            String city,
            LocalDate startDate,
            LocalDate endDate,
            String status,
            long checkinCount
    ) {}

    public record ConventionCityCluster(
            String countryCode,
            String provinceCode,
            String cityCode,
            String cityName,
            int conventionCount,
            int upcomingCount,
            long totalCheckins,
            List<ConventionMapItem> conventions
    ) {}

    public record UserCityBubble(
            String countryCode,
            String provinceCode,
            String cityCode,
            long memberCount
    ) {}

    public record UserMapCard(
            Long userId,
            String username,
            String nickname,
            Long avatarMediaId,
            String cityCode,
            String primaryFursonaName,
            String primaryFursonaSpecies,
            String mapTagline,
            List<String> mapTags
    ) {}

    public record UserCityMemberPage(
            String cityCode,
            int page,
            int size,
            boolean hasMore,
            List<UserMapCard> items
    ) {}

    public record MyMapSettingResponse(
            boolean showOnUserMap,
            String countryCode,
            String provinceCode,
            String cityCode,
            String mapTagline,
            List<String> mapTags,
            boolean minorAccount,
            String safetyNotice
    ) {}

    public record UpdateMyMapSettingRequest(
            boolean showOnUserMap,
            @Pattern(regexp = "^[A-Z]{2}$", message = "countryCode must be 2 uppercase letters")
            String countryCode,
            @Size(max = 16)
            @Pattern(regexp = "^[A-Za-z0-9_-]*$", message = "Invalid provinceCode")
            String provinceCode,
            @Size(max = 16)
            @Pattern(regexp = "^[A-Za-z0-9_-]*$", message = "Invalid cityCode")
            String cityCode,
            @Size(max = 120)
            String mapTagline,
            @Size(max = 10)
            List<@Size(max = 24) String> mapTags
    ) {}
}
