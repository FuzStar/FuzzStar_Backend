package com.fuzstar.backend.compliance.age.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.compliance.age.model.UserAgeProfile;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserAgeProfileMapper extends BaseMapper<UserAgeProfile> {
}
