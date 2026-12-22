package com.fuzstar.backend.security.mfa.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.security.mfa.UserRecoveryCode;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserRecoveryCodeMapper extends BaseMapper<UserRecoveryCode> {
}
