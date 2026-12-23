package com.fuzstar.backend.security.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.security.auth.model.UserPasswordHistory;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserPasswordHistoryMapper extends BaseMapper<UserPasswordHistory> {
}
