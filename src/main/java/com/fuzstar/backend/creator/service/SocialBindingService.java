package com.fuzstar.backend.creator.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.creator.mapper.UserSocialBindingMapper;
import com.fuzstar.backend.creator.model.UserSocialBinding;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class SocialBindingService {
    private static final Set<String> ALLOWED_PROVIDERS = Set.of("BILIBILI", "QQ", "GITHUB", "DISCORD", "BLUESKY");

    private final UserSocialBindingMapper bindingMapper;
    private final DynamicConfigService configService;

    public SocialBindingService(UserSocialBindingMapper bindingMapper, DynamicConfigService configService) {
        this.bindingMapper = bindingMapper;
        this.configService = configService;
    }

    @Transactional
    public UserSocialBinding bind(Long userId, String provider, String externalUid, String profileUrl, String displayName) {
        assertEnabled();
        String normProvider = provider == null ? "" : provider.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_PROVIDERS.contains(normProvider)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Unsupported provider: " + normProvider);
        }
        String uid = externalUid == null ? "" : externalUid.trim();
        if (uid.isEmpty() || uid.length() > 128) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "externalUid is required");
        }
        String url = profileUrl == null ? "" : profileUrl.trim();
        CommissionBoardService.validateHttpsUrl(url);

        UserSocialBinding existing = bindingMapper.selectOne(new LambdaQueryWrapper<UserSocialBinding>()
                .eq(UserSocialBinding::getUserId, userId)
                .eq(UserSocialBinding::getProvider, normProvider)
                .last("LIMIT 1"));
        UserSocialBinding row = existing == null ? new UserSocialBinding() : existing;
        row.setUserId(userId);
        row.setProvider(normProvider);
        row.setExternalUid(uid);
        row.setProfileUrl(url);
        row.setDisplayName(displayName == null ? "" : displayName.trim());
        row.setVerified(false);
        if (existing == null) {
            row.setCreatedAt(OffsetDateTime.now());
            bindingMapper.insert(row);
        } else {
            bindingMapper.updateById(row);
        }
        return row;
    }

    public List<UserSocialBinding> listMine(Long userId) {
        assertEnabled();
        return bindingMapper.selectList(new LambdaQueryWrapper<UserSocialBinding>()
                .eq(UserSocialBinding::getUserId, userId)
                .orderByAsc(UserSocialBinding::getProvider));
    }

    @Transactional
    public void unbind(Long userId, String provider) {
        assertEnabled();
        String normProvider = provider == null ? "" : provider.trim().toUpperCase(Locale.ROOT);
        bindingMapper.delete(new LambdaQueryWrapper<UserSocialBinding>()
                .eq(UserSocialBinding::getUserId, userId)
                .eq(UserSocialBinding::getProvider, normProvider));
    }

    private void assertEnabled() {
        if (!configService.getBoolean("feature.social_bindings.enabled")) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED, "Social bindings are currently disabled");
        }
    }
}
