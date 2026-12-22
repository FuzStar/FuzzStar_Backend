package com.fuzstar.backend.social.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ApiResponse;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.auth.AuthPrincipal;
import com.fuzstar.backend.social.mapper.UserMutedFilterMapper;
import com.fuzstar.backend.social.model.UserMutedFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/users/me/muted-filters")
@Tag(name = "Muted Tags & Keywords")
public class MutedFilterController {

    private final UserMutedFilterMapper filterMapper;
    private final DynamicConfigService configService;

    public MutedFilterController(UserMutedFilterMapper filterMapper, DynamicConfigService configService) {
        this.filterMapper = filterMapper;
        this.configService = configService;
    }

    @GetMapping
    public ApiResponse<List<UserMutedFilter>> list(@AuthenticationPrincipal AuthPrincipal principal) {
        return ApiResponse.ok(filterMapper.selectList(new LambdaQueryWrapper<UserMutedFilter>()
                .eq(UserMutedFilter::getUserId, principal.userId())
                .orderByDesc(UserMutedFilter::getCreatedAt)));
    }

    @PostMapping
    @Operation(summary = "Add a muted TAG or KEYWORD filter for personal feed filtering")
    public ApiResponse<UserMutedFilter> add(@Valid @RequestBody AddFilterRequest req,
                                            @AuthenticationPrincipal AuthPrincipal principal) {
        int maxCount = configService.getInt("identity.muted_filters.max_count");
        long current = filterMapper.selectCount(new LambdaQueryWrapper<UserMutedFilter>()
                .eq(UserMutedFilter::getUserId, principal.userId()));
        if (current >= maxCount) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Muted filter limit reached: " + maxCount);
        }
        UserMutedFilter f = new UserMutedFilter();
        f.setUserId(principal.userId());
        f.setFilterType(req.filterType().toUpperCase());
        f.setFilterValue(req.filterValue().trim().toLowerCase());
        f.setCreatedAt(OffsetDateTime.now());
        filterMapper.insert(f);
        return ApiResponse.ok(f);
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal principal) {
        UserMutedFilter f = filterMapper.selectById(id);
        if (f == null || !f.getUserId().equals(principal.userId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Muted filter not found");
        }
        filterMapper.deleteById(id);
        return ApiResponse.ok();
    }

    public record AddFilterRequest(
            @NotBlank @Pattern(regexp = "TAG|KEYWORD") String filterType,
            @NotBlank @Size(max = 80) String filterValue
    ) {}
}
