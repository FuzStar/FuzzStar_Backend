package com.fuzstar.backend.security.mfa.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.security.mfa.UserMfaTotp;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserMfaTotpMapper extends BaseMapper<UserMfaTotp> {
}
