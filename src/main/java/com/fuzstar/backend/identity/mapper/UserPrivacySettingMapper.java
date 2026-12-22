package com.fuzstar.backend.identity.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.identity.model.UserPrivacySetting;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserPrivacySettingMapper extends BaseMapper<UserPrivacySetting> {
}
