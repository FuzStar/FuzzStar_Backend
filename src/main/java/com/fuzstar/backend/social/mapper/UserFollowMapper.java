package com.fuzstar.backend.social.mapper;

import org.apache.ibatis.annotations.*;

@Mapper
public interface UserFollowMapper {
    @Insert("INSERT INTO user_follows (follower_id, followee_id) VALUES (#{followerId}, #{followeeId}) ON CONFLICT DO NOTHING")
    int follow(@Param("followerId") Long followerId, @Param("followeeId") Long followeeId);

    @Delete("DELETE FROM user_follows WHERE follower_id = #{followerId} AND followee_id = #{followeeId}")
    int unfollow(@Param("followerId") Long followerId, @Param("followeeId") Long followeeId);

    @Select("SELECT EXISTS(SELECT 1 FROM user_follows WHERE follower_id = #{followerId} AND followee_id = #{followeeId})")
    boolean isFollowing(@Param("followerId") Long followerId, @Param("followeeId") Long followeeId);

    @Select("SELECT followee_id FROM user_follows WHERE follower_id = #{followerId}")
    java.util.List<Long> findFolloweeIds(@Param("followerId") Long followerId);
}
