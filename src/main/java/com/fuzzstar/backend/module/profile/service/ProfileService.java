package com.fuzzstar.backend.module.profile.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.ProfileProperties;
import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.mapper.UserMapper;
import com.fuzzstar.backend.module.profile.entity.FursonaProfileEntity;
import com.fuzzstar.backend.module.profile.mapper.FursonaProfileMapper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 兽设档案的读写与隐私控制。
 * 隐私级别：0 公开、1 登录可见、2 仅自己。当前 /api 下全部接口均需登录，
 * 0 与 1 的实际差异要到公开主页上线后才体现。
 */
@Service
public class ProfileService {

    /** 头像在独立上传功能落地前允许填外链，只放行 http/https */
    private static final Pattern AVATAR_URL = Pattern.compile("^https?://\\S{1,500}$");
    private static final int MAX_COLORS = 10;
    private static final int MAX_COLOR_LENGTH = 24;
    private static final int MAX_SPECIES_LENGTH = 32;
    private static final int MAX_GENDER_LENGTH = 16;

    private final FursonaProfileMapper profileMapper;
    private final UserMapper userMapper;
    private final ProfileProperties props;

    public ProfileService(FursonaProfileMapper profileMapper, UserMapper userMapper, ProfileProperties props) {
        this.profileMapper = profileMapper;
        this.userMapper = userMapper;
        this.props = props;
    }

    public record ProfileView(long userId, String username, String nickname,
                              String species, List<String> furColors, String gender,
                              String backstory, String avatarUrl, int privacy,
                              String updatedAt) {
    }

    public ProfileView viewOwn(long userId) {
        return toView(byUser(userId), userId);
    }

    public ProfileView viewOther(long viewerId, long targetId) {
        FursonaProfileEntity entity = byUser(targetId);
        if (entity != null && entity.getPrivacy() != null && entity.getPrivacy() == 2
                && viewerId != targetId) {
            throw new BizException(ErrorCode.PROFILE_HIDDEN);
        }
        return toView(entity, targetId);
    }

    public ProfileView update(long userId, UpdateCmd cmd) {
        FursonaProfileEntity entity = byUser(userId);
        boolean isNew = entity == null;
        if (isNew) {
            entity = new FursonaProfileEntity();
            entity.setUserId(userId);
            entity.setPrivacy(0);
            entity.setCreatedAt(LocalDateTime.now());
        }

        if (cmd.species() != null) {
            entity.setSpecies(normalizeBrief(cmd.species(), MAX_SPECIES_LENGTH, "物种"));
        }
        if (cmd.gender() != null) {
            entity.setGender(normalizeBrief(cmd.gender(), MAX_GENDER_LENGTH, "性别"));
        }
        if (cmd.furColors() != null) {
            entity.setFurColors(String.join(",", normalizeColors(cmd.furColors())));
        }
        if (cmd.backstory() != null) {
            String text = cmd.backstory().strip();
            if (text.length() > props.maxBackstory()) {
                throw new BizException(ErrorCode.PARAM_INVALID,
                        "背景故事最长 " + props.maxBackstory() + " 字");
            }
            entity.setBackstory(text.isEmpty() ? null : text);
        }
        if (cmd.avatarUrl() != null) {
            String url = cmd.avatarUrl().strip();
            if (!url.isEmpty() && !AVATAR_URL.matcher(url).matches()) {
                throw new BizException(ErrorCode.PARAM_INVALID, "头像地址必须是 http/https 链接");
            }
            entity.setAvatarUrl(url.isEmpty() ? null : url);
        }
        if (cmd.privacy() != null) {
            if (cmd.privacy() < 0 || cmd.privacy() > 2) {
                throw new BizException(ErrorCode.PARAM_INVALID, "隐私级别取值 0/1/2");
            }
            entity.setPrivacy(cmd.privacy());
        }

        entity.setUpdatedAt(LocalDateTime.now());
        if (isNew) {
            profileMapper.insert(entity);
        } else {
            profileMapper.updateById(entity);
        }
        return toView(entity, userId);
    }

    private FursonaProfileEntity byUser(long userId) {
        return profileMapper.selectOne(new LambdaQueryWrapper<FursonaProfileEntity>()
                .eq(FursonaProfileEntity::getUserId, userId));
    }

    private String normalizeBrief(String raw, int max, String label) {
        String text = raw.strip();
        if (text.length() > max) {
            throw new BizException(ErrorCode.PARAM_INVALID, label + "最长 " + max + " 字");
        }
        return text.isEmpty() ? null : text;
    }

    private List<String> normalizeColors(List<String> raw) {
        List<String> colors = raw.stream()
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .toList();
        if (colors.size() > MAX_COLORS) {
            throw new BizException(ErrorCode.PARAM_INVALID, "毛色最多 " + MAX_COLORS + " 项");
        }
        for (String color : colors) {
            if (color.length() > MAX_COLOR_LENGTH) {
                throw new BizException(ErrorCode.PARAM_INVALID,
                        "单个毛色最长 " + MAX_COLOR_LENGTH + " 字：" + color);
            }
        }
        return colors;
    }

    private ProfileView toView(FursonaProfileEntity entity, long userId) {
        String username = null;
        String nickname = null;
        UserEntity user = userMapper.selectById(userId);
        if (user != null) {
            username = user.getUsername();
            nickname = user.getNickname();
        }
        List<String> colors = entity == null || !StringUtils.hasText(entity.getFurColors())
                ? List.of()
                : Arrays.asList(entity.getFurColors().split(","));
        return new ProfileView(userId, username, nickname,
                entity == null ? null : entity.getSpecies(),
                colors,
                entity == null ? null : entity.getGender(),
                entity == null ? null : entity.getBackstory(),
                entity == null ? null : entity.getAvatarUrl(),
                entity == null || entity.getPrivacy() == null ? 0 : entity.getPrivacy(),
                entity == null || entity.getUpdatedAt() == null ? null
                        : entity.getUpdatedAt().toString());
    }

    public record UpdateCmd(String species, List<String> furColors, String gender,
                            String backstory, String avatarUrl, Integer privacy) {
    }
}
