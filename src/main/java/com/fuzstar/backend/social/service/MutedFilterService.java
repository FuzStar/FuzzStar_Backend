package com.fuzstar.backend.social.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.social.mapper.UserMutedFilterMapper;
import com.fuzstar.backend.social.model.UserMutedFilter;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

@Service
public class MutedFilterService {

    private final UserMutedFilterMapper filterMapper;
    private final DynamicConfigService configService;

    public MutedFilterService(UserMutedFilterMapper filterMapper, DynamicConfigService configService) {
        this.filterMapper = filterMapper;
        this.configService = configService;
    }

    public List<UserMutedFilter> list(Long userId) {
        return filterMapper.selectList(new LambdaQueryWrapper<UserMutedFilter>()
                .eq(UserMutedFilter::getUserId, userId)
                .orderByDesc(UserMutedFilter::getCreatedAt));
    }

    public UserMutedFilter add(Long userId, String filterType, String filterValue) {
        int maxCount = configService.getInt("identity.muted_filters.max_count");
        long current = filterMapper.selectCount(new LambdaQueryWrapper<UserMutedFilter>()
                .eq(UserMutedFilter::getUserId, userId));
        if (current >= maxCount) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Muted filter limit reached: " + maxCount);
        }
        UserMutedFilter f = new UserMutedFilter();
        f.setUserId(userId);
        f.setFilterType(filterType.toUpperCase());
        f.setFilterValue(filterValue.trim().toLowerCase());
        f.setCreatedAt(OffsetDateTime.now());
        filterMapper.insert(f);
        return f;
    }

    public void delete(Long id, Long userId) {
        UserMutedFilter f = filterMapper.selectById(id);
        if (f == null || !f.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Muted filter not found");
        }
        filterMapper.deleteById(id);
    }
}
