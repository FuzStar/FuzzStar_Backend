package com.fuzstar.backend.security.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.security.auth.model.UserRefreshToken;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserRefreshTokenMapper extends BaseMapper<UserRefreshToken> {

    @Update("UPDATE user_refresh_tokens SET status = 'ROTATED' WHERE token_hash = #{tokenHash} AND status = 'ACTIVE'")
    int markRotatedIfActive(@Param("tokenHash") String tokenHash);

    @Update("UPDATE user_refresh_tokens SET status = 'REVOKED' WHERE family_id = #{familyId}")
    int revokeByFamily(@Param("familyId") String familyId);

    @Delete("DELETE FROM user_refresh_tokens WHERE expires_at < NOW()")
    int deleteExpired();
}
