package com.fuzstar.backend.forum.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.forum.model.ForumPostLike;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ForumPostLikeMapper extends BaseMapper<ForumPostLike> {

    @Insert("INSERT INTO forum_post_likes (post_id, user_id, created_at) VALUES (#{postId}, #{userId}, NOW()) ON CONFLICT DO NOTHING")
    int like(@Param("postId") Long postId, @Param("userId") Long userId);

    @Delete("DELETE FROM forum_post_likes WHERE post_id = #{postId} AND user_id = #{userId}")
    int unlike(@Param("postId") Long postId, @Param("userId") Long userId);
}
