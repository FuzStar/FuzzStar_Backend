package com.fuzstar.backend.security.webauthn.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.security.webauthn.model.UserWebauthnCredential;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserWebauthnCredentialMapper extends BaseMapper<UserWebauthnCredential> {
}
