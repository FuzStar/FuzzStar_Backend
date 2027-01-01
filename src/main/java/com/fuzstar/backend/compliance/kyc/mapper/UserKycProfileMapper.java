package com.fuzstar.backend.compliance.kyc.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.compliance.kyc.model.UserKycProfile;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserKycProfileMapper extends BaseMapper<UserKycProfile> {
}
