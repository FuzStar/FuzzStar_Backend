package com.fuzstar.backend.identity.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.identity.model.InviteCode;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface InviteCodeMapper extends BaseMapper<InviteCode> {
    @Update("""
            UPDATE invite_codes
            SET used_count = used_count + 1
            WHERE code = #{code}
              AND enabled = TRUE
              AND used_count < max_uses
              AND (expires_at IS NULL OR expires_at > NOW())
            """)
    int tryConsume(@Param("code") String code);
}
