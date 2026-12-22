package com.fuzstar.backend.penalty.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.penalty.model.UserPenalty;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserPenaltyMapper extends BaseMapper<UserPenalty> {
    @Update("""
            UPDATE user_penalties
            SET status = 'EXPIRED', lifted_by_method = 'WAIT_EXPIRY', lifted_at = NOW(), updated_at = NOW()
            WHERE status = 'ACTIVE'
              AND expires_at IS NOT NULL
              AND expires_at <= NOW()
            """)
    int markExpiredPenalties();
}
