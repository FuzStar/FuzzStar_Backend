package com.fuzstar.backend.identity.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.identity.model.AccountDeletionRequest;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AccountDeletionRequestMapper extends BaseMapper<AccountDeletionRequest> {
}
