package com.fuzstar.backend.social.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CommentLikeMapper {
    @Insert("INSERT INTO comment_likes (comment_id, user_id) VALUES (#{commentId}, #{userId}) ON CONFLICT DO NOTHING")
    int like(@Param("commentId") Long commentId, @Param("userId") Long userId);

    @Delete("DELETE FROM comment_likes WHERE comment_id = #{commentId} AND user_id = #{userId}")
    int unlike(@Param("commentId") Long commentId, @Param("userId") Long userId);

    @Update("UPDATE comments SET like_count = GREATEST(0, like_count + #{delta}) WHERE id = #{commentId}")
    int adjustLikeCount(@Param("commentId") Long commentId, @Param("delta") int delta);
}
