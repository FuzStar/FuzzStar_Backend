package com.fuzstar.backend.security.mfa;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserRecoveryCodeMapper extends BaseMapper<UserRecoveryCode> {
}
