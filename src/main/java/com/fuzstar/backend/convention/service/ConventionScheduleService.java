package com.fuzstar.backend.convention.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.time.AppTimeService;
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
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ConventionScheduleService {

    private final ConventionScheduleMapper scheduleMapper;
    private final ConventionScheduleBookmarkMapper bookmarkMapper;
    private final ConventionCheckinMapper checkinMapper;
    private final FursuitLogMapper fursuitLogMapper;
    private final ArtworkMapper artworkMapper;
    private final AppTimeService appTimeService;

    public ConventionScheduleService(ConventionScheduleMapper scheduleMapper,
                                     ConventionScheduleBookmarkMapper bookmarkMapper,
                                     ConventionCheckinMapper checkinMapper,
                                     FursuitLogMapper fursuitLogMapper,
                                     ArtworkMapper artworkMapper,
                                     AppTimeService appTimeService) {
        this.scheduleMapper = scheduleMapper;
        this.bookmarkMapper = bookmarkMapper;
        this.checkinMapper = checkinMapper;
        this.fursuitLogMapper = fursuitLogMapper;
        this.artworkMapper = artworkMapper;
        this.appTimeService = appTimeService;
    }

    public List<ConventionSchedule> listSchedules(Long conventionId) {
        return scheduleMapper.selectList(new LambdaQueryWrapper<ConventionSchedule>()
                .eq(ConventionSchedule::getConventionId, conventionId)
                .orderByAsc(ConventionSchedule::getStartAt));
    }

    public ConventionSchedule createSchedule(Long conventionId, String title, String stageLocation,
                                             String description, OffsetDateTime startAt, OffsetDateTime endAt,
                                             Long creatorId) {
        if (endAt != null && !endAt.isAfter(startAt)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Schedule endAt must be after startAt");
        }
        ConventionSchedule s = new ConventionSchedule();
        s.setConventionId(conventionId);
        s.setTitle(title.trim());
        s.setStageLocation(stageLocation == null ? "" : stageLocation.trim());
        s.setDescription(description == null ? "" : description.trim());
        s.setStartAt(startAt);
        s.setEndAt(endAt);
        s.setCreatedBy(creatorId);
        s.setCreatedAt(OffsetDateTime.now());
        scheduleMapper.insert(s);
        return s;
    }

    public void bookmark(Long scheduleId, Long userId) {
        if (scheduleMapper.selectById(scheduleId) == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Schedule not found");
        }
        ConventionScheduleBookmark existing = bookmarkMapper.selectOne(new LambdaQueryWrapper<ConventionScheduleBookmark>()
                .eq(ConventionScheduleBookmark::getScheduleId, scheduleId)
                .eq(ConventionScheduleBookmark::getUserId, userId));
        if (existing == null) {
            ConventionScheduleBookmark bm = new ConventionScheduleBookmark();
            bm.setScheduleId(scheduleId);
            bm.setUserId(userId);
            bm.setCreatedAt(OffsetDateTime.now());
            bookmarkMapper.insert(bm);
        }
    }

    public void unbookmark(Long scheduleId, Long userId) {
        bookmarkMapper.delete(new LambdaQueryWrapper<ConventionScheduleBookmark>()
                .eq(ConventionScheduleBookmark::getScheduleId, scheduleId)
                .eq(ConventionScheduleBookmark::getUserId, userId));
    }

    public List<ConventionSchedule> myBookmarks(Long userId) {
        List<Long> ids = bookmarkMapper.selectList(new LambdaQueryWrapper<ConventionScheduleBookmark>()
                        .eq(ConventionScheduleBookmark::getUserId, userId))
                .stream().map(ConventionScheduleBookmark::getScheduleId).toList();
        if (ids.isEmpty()) {
            return List.of();
        }
        return scheduleMapper.selectList(new LambdaQueryWrapper<ConventionSchedule>()
                .in(ConventionSchedule::getId, ids)
                .orderByAsc(ConventionSchedule::getStartAt));
    }

    public Map<String, Object> yearlyRecap(Long userId, Integer year) {
        int y = (year == null || year < 2000 || year > 2100) ? appTimeService.businessToday().getYear() : year;
        OffsetDateTime start = OffsetDateTime.of(y, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime end = start.plusYears(1);

        long checkins = checkinMapper.selectCount(new LambdaQueryWrapper<ConventionCheckin>()
                .eq(ConventionCheckin::getUserId, userId)
                .ge(ConventionCheckin::getCreatedAt, start)
                .lt(ConventionCheckin::getCreatedAt, end));
        long outings = fursuitLogMapper.selectCount(new LambdaQueryWrapper<FursuitLog>()
                .eq(FursuitLog::getOwnerUserId, userId)
                .eq(FursuitLog::getLogType, "OUTING_PUBLIC")
                .ge(FursuitLog::getCreatedAt, start)
                .lt(FursuitLog::getCreatedAt, end));
        long artworks = artworkMapper.selectCount(new LambdaQueryWrapper<Artwork>()
                .eq(Artwork::getAuthorUserId, userId)
                .eq(Artwork::getPublishStatus, "PUBLISHED")
                .isNull(Artwork::getDeletedAt)
                .ge(Artwork::getPublishedAt, start)
                .lt(Artwork::getPublishedAt, end));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("year", y);
        res.put("conventionCheckins", checkins);
        res.put("fursuitOutings", outings);
        res.put("publishedArtworks", artworks);
        return res;
    }
}
