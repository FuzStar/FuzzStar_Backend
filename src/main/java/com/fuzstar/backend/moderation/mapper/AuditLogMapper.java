package com.fuzstar.backend.moderation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.common.mybatis.JsonbStringTypeHandler;
import com.fuzstar.backend.moderation.model.AuditLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AuditLogMapper extends BaseMapper<AuditLog> {

    @Select("SELECT pg_advisory_xact_lock(71020261222)::text")
    String lockAuditChain();

    @Select("SELECT * FROM audit_logs WHERE entry_hash <> '' ORDER BY id DESC LIMIT 1")
    @Results({
            @Result(column = "details", property = "details", typeHandler = JsonbStringTypeHandler.class)
    })
    AuditLog selectLatest();

    @Select("SELECT * FROM audit_logs ORDER BY id ASC LIMIT #{limit} OFFSET #{offset}")
    @Results({
            @Result(column = "details", property = "details", typeHandler = JsonbStringTypeHandler.class)
    })
    List<AuditLog> selectBatchOrdered(@Param("offset") long offset, @Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM audit_logs")
    long countAll();
}
