package com.fuzstar.backend.forum.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.forum.model.ForumPostReaction;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ForumPostReactionMapper extends BaseMapper<ForumPostReaction> {

    @Insert("INSERT INTO forum_post_reactions (post_id, user_id, reaction_code, created_at) VALUES (#{postId}, #{userId}, #{code}, NOW()) ON CONFLICT DO NOTHING")
    int addReaction(@Param("postId") Long postId, @Param("userId") Long userId, @Param("code") String code);

    @Delete("DELETE FROM forum_post_reactions WHERE post_id = #{postId} AND user_id = #{userId} AND reaction_code = #{code}")
    int removeReaction(@Param("postId") Long postId, @Param("userId") Long userId, @Param("code") String code);
}
