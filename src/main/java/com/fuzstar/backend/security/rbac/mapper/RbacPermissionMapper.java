package com.fuzstar.backend.security.rbac.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.security.rbac.model.RbacPermission;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface RbacPermissionMapper extends BaseMapper<RbacPermission> {
}
