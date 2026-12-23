package com.fuzstar.backend.convention.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.convention.mapper.ConventionCheckinMapper;
import com.fuzstar.backend.convention.mapper.ConventionScheduleBookmarkMapper;
import com.fuzstar.backend.convention.mapper.ConventionScheduleMapper;
import com.fuzstar.backend.convention.model.ConventionCheckin;
import com.fuzstar.backend.convention.model.ConventionSchedule;
import com.fuzstar.backend.convention.model.ConventionScheduleBookmark;
import com.fuzstar.backend.fursona.mapper.FursuitLogMapper;
import com.fuzstar.backend.fursona.model.FursuitLog;
import com.fuzstar.backend.gallery.mapper.ArtworkMapper;
import com.fuzstar.backend.gallery.model.Artwork;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Convention Schedules (Pure Wiki) & Yearly Recap")
public class ConventionScheduleController {

    private final ConventionScheduleMapper scheduleMapper;
    private final ConventionScheduleBookmarkMapper bookmarkMapper;
    private final ConventionCheckinMapper checkinMapper;
    private final FursuitLogMapper fursuitLogMapper;
    private final ArtworkMapper artworkMapper;

    public ConventionScheduleController(ConventionScheduleMapper scheduleMapper,
                                        ConventionScheduleBookmarkMapper bookmarkMapper,
                                        ConventionCheckinMapper checkinMapper,
                                        FursuitLogMapper fursuitLogMapper,
                                        ArtworkMapper artworkMapper) {
        this.scheduleMapper = scheduleMapper;
        this.bookmarkMapper = bookmarkMapper;
        this.checkinMapper = checkinMapper;
        this.fursuitLogMapper = fursuitLogMapper;
        this.artworkMapper = artworkMapper;
    }

    @GetMapping("/api/v1/conventions/{conventionId}/schedules")
    public ApiResponse<List<ConventionSchedule>> listSchedules(@PathVariable Long conventionId) {
        return ApiResponse.ok(scheduleMapper.selectList(new LambdaQueryWrapper<ConventionSchedule>()
                .eq(ConventionSchedule::getConventionId, conventionId)
                .orderByAsc(ConventionSchedule::getStartAt)));
    }

    @PostMapping("/api/v1/admin/conventions/{conventionId}/schedules")
    @PreAuthorize("hasAnyRole('ADMIN','MODERATOR')")
    public ApiResponse<ConventionSchedule> createSchedule(@PathVariable Long conventionId,
                                                          @Valid @RequestBody CreateScheduleRequest req,
                                                          @AuthenticationPrincipal AuthPrincipal principal) {
        if (req.endAt() != null && !req.endAt().isAfter(req.startAt())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Schedule endAt must be after startAt");
        }
        ConventionSchedule s = new ConventionSchedule();
        s.setConventionId(conventionId);
        s.setTitle(req.title().trim());
        s.setStageLocation(req.stageLocation() == null ? "" : req.stageLocation().trim());
        s.setDescription(req.description() == null ? "" : req.description().trim());
        s.setStartAt(req.startAt());
        s.setEndAt(req.endAt());
        s.setCreatedBy(principal.userId());
        s.setCreatedAt(OffsetDateTime.now());
        scheduleMapper.insert(s);
        return ApiResponse.ok(s);
    }

    @PostMapping("/api/v1/conventions/schedules/{scheduleId}/bookmark")
    public ApiResponse<Void> bookmark(@PathVariable Long scheduleId, @AuthenticationPrincipal AuthPrincipal principal) {
        if (scheduleMapper.selectById(scheduleId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Schedule not found");
        }
        ConventionScheduleBookmark existing = bookmarkMapper.selectOne(new LambdaQueryWrapper<ConventionScheduleBookmark>()
                .eq(ConventionScheduleBookmark::getScheduleId, scheduleId)
                .eq(ConventionScheduleBookmark::getUserId, principal.userId()));
        if (existing == null) {
            ConventionScheduleBookmark bm = new ConventionScheduleBookmark();
            bm.setScheduleId(scheduleId);
            bm.setUserId(principal.userId());
            bm.setCreatedAt(OffsetDateTime.now());
            bookmarkMapper.insert(bm);
        }
        return ApiResponse.ok();
    }

    @DeleteMapping("/api/v1/conventions/schedules/{scheduleId}/bookmark")
    public ApiResponse<Void> unbookmark(@PathVariable Long scheduleId, @AuthenticationPrincipal AuthPrincipal principal) {
        bookmarkMapper.delete(new LambdaQueryWrapper<ConventionScheduleBookmark>()
                .eq(ConventionScheduleBookmark::getScheduleId, scheduleId)
                .eq(ConventionScheduleBookmark::getUserId, principal.userId()));
        return ApiResponse.ok();
    }

    @GetMapping("/api/v1/conventions/schedules/my-bookmarks")
    public ApiResponse<List<ConventionSchedule>> myBookmarks(@AuthenticationPrincipal AuthPrincipal principal) {
        List<Long> ids = bookmarkMapper.selectList(new LambdaQueryWrapper<ConventionScheduleBookmark>()
                        .eq(ConventionScheduleBookmark::getUserId, principal.userId()))
                .stream().map(ConventionScheduleBookmark::getScheduleId).toList();
        if (ids.isEmpty()) {
            return ApiResponse.ok(List.of());
        }
        return ApiResponse.ok(scheduleMapper.selectList(new LambdaQueryWrapper<ConventionSchedule>()
                .in(ConventionSchedule::getId, ids)
                .orderByAsc(ConventionSchedule::getStartAt)));
    }

    @GetMapping("/api/v1/users/me/yearly-recap")
    @Operation(summary = "Aggregate current user's yearly convention check-ins, fursuit outings, and published artworks")
    public ApiResponse<Map<String, Object>> yearlyRecap(@RequestParam(required = false) Integer year,
                                                        @AuthenticationPrincipal AuthPrincipal principal) {
        int y = (year == null || year < 2000 || year > 2100) ? LocalDate.now().getYear() : year;
        OffsetDateTime start = OffsetDateTime.of(y, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime end = start.plusYears(1);

        long checkins = checkinMapper.selectCount(new LambdaQueryWrapper<ConventionCheckin>()
                .eq(ConventionCheckin::getUserId, principal.userId())
                .ge(ConventionCheckin::getCreatedAt, start)
                .lt(ConventionCheckin::getCreatedAt, end));
        long outings = fursuitLogMapper.selectCount(new LambdaQueryWrapper<FursuitLog>()
                .eq(FursuitLog::getOwnerUserId, principal.userId())
                .eq(FursuitLog::getLogType, "OUTING_PUBLIC")
                .ge(FursuitLog::getCreatedAt, start)
                .lt(FursuitLog::getCreatedAt, end));
        long artworks = artworkMapper.selectCount(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getAuthorUserId, principal.userId())
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .ge(Artwork::getPublishedAt, start)
                .lt(Artwork::getPublishedAt, end));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("year", y);
        res.put("conventionCheckins", checkins);
        res.put("fursuitOutings", outings);
        res.put("publishedArtworks", artworks);
        return ApiResponse.ok(res);
    }

    public record CreateScheduleRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 200) String stageLocation,
            @Size(max = 4000) String description,
            @NotNull OffsetDateTime startAt,
            OffsetDateTime endAt
    ) {}
}
