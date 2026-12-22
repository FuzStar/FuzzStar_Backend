package com.fuzstar.backend.identity.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.identity.model.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserMapper extends BaseMapper<User> {
    @Select("SELECT * FROM users WHERE LOWER(email) = LOWER(#{email}) AND deleted_at IS NULL LIMIT 1")
    User findByEmailActive(@Param("email") String email);

    @Select("SELECT * FROM users WHERE LOWER(username) = LOWER(#{username}) AND deleted_at IS NULL LIMIT 1")
    User findByUsernameActive(@Param("username") String username);

    @Update("UPDATE users SET security_version = security_version + 1, updated_at = NOW() WHERE id = #{userId}")
    int incrementSecurityVersion(@Param("userId") Long userId);
}
