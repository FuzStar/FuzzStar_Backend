package com.fuzstar.backend.identity.mapper;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface UserBlockMapper {
    @Insert("INSERT INTO user_blocks (blocker_id, blocked_id) VALUES (#{blockerId}, #{blockedId}) ON CONFLICT DO NOTHING")
    int insertBlock(@Param("blockerId") Long blockerId, @Param("blockedId") Long blockedId);

    @Delete("DELETE FROM user_blocks WHERE blocker_id = #{blockerId} AND blocked_id = #{blockedId}")
    int deleteBlock(@Param("blockerId") Long blockerId, @Param("blockedId") Long blockedId);

    @Select("SELECT EXISTS(SELECT 1 FROM user_blocks WHERE (blocker_id = #{a} AND blocked_id = #{b}) OR (blocker_id = #{b} AND blocked_id = #{a}))")
    boolean isBlockedEitherWay(@Param("a") Long userA, @Param("b") Long userB);

    @Select("SELECT blocked_id FROM user_blocks WHERE blocker_id = #{userId}")
    List<Long> findBlockedIds(@Param("userId") Long userId);
}
