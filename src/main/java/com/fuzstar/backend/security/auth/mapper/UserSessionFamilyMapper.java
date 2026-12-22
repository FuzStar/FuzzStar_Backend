package com.fuzstar.backend.security.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.security.auth.model.UserSessionFamily;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserSessionFamilyMapper extends BaseMapper<UserSessionFamily> {

    @Update("UPDATE user_session_families SET revoked = TRUE WHERE family_id = #{familyId}")
    int markRevoked(@Param("familyId") String familyId);

    @Update("UPDATE user_session_families SET revoked = TRUE WHERE user_id = #{userId}")
    int markAllRevokedForUser(@Param("userId") Long userId);

    @Delete("DELETE FROM user_session_families WHERE expires_at < NOW() OR revoked = TRUE")
    int deleteExpiredOrRevoked();
}
