package com.fuzzstar.backend.module.profile.controller;

import com.fuzzstar.backend.common.api.ApiResult;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.ProfileProperties;
import com.fuzzstar.backend.module.profile.service.ProfileService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 兽设档案接口。修改类请求只更新客户端提交了的字段，没带的字段保持原样。
 */
@RestController
@RequestMapping("/api/profile")
public class ProfileController {

    private final ProfileService profileService;
    private final ProfileProperties props;

    public ProfileController(ProfileService profileService, ProfileProperties props) {
        this.profileService = profileService;
        this.props = props;
    }

    public record UpdateReq(
            String species,
            List<String> furColors,
            String gender,
            String backstory,
            String avatarUrl,
            Integer privacy) {
    }

    public record MetaResp(List<String> speciesOptions, int backstoryMaxLength,
                           List<PrivacyOption> privacyOptions) {
    }

    public record PrivacyOption(int code, String label) {
    }

    @GetMapping("/meta")
    public ApiResult<MetaResp> meta() {
        List<PrivacyOption> options = new ArrayList<>();
        List<String> labels = props.privacyLabels() == null ? List.of() : props.privacyLabels();
        for (int i = 0; i < labels.size() && i <= 2; i++) {
            options.add(new PrivacyOption(i, labels.get(i)));
        }
        List<String> species = props.speciesOptions() == null ? List.of() : props.speciesOptions();
        return ApiResult.ok(new MetaResp(species, props.maxBackstory(), options));
    }

    @GetMapping
    public ApiResult<ProfileService.ProfileView> mine(@AuthenticationPrincipal Jwt jwt) {
        return ApiResult.ok(profileService.viewOwn(currentUserId(jwt)));
    }

    @PutMapping
    public ApiResult<ProfileService.ProfileView> update(@AuthenticationPrincipal Jwt jwt,
                                                        @RequestBody UpdateReq req) {
        // null 字段表示"不修改"，与"清空该字段"（传空串/空列表）区分开
        ProfileService.UpdateCmd cmd = new ProfileService.UpdateCmd(
                req.species(), req.furColors(), req.gender(),
                req.backstory(), req.avatarUrl(), req.privacy());
        return ApiResult.ok(profileService.update(currentUserId(jwt), cmd));
    }

    @GetMapping("/{userId}")
    public ApiResult<ProfileService.ProfileView> other(@AuthenticationPrincipal Jwt jwt,
                                                       @PathVariable long userId) {
        return ApiResult.ok(profileService.viewOther(currentUserId(jwt), userId));
    }

    private long currentUserId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.PARAM_INVALID, "令牌主体无效");
        }
    }
}
