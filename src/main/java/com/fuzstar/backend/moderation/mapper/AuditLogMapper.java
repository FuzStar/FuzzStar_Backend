package com.fuzstar.backend.moderation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.moderation.model.AuditLog;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AuditLogMapper extends BaseMapper<AuditLog> {
}
