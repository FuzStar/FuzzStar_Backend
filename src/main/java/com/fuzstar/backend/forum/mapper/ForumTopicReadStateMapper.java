package com.fuzstar.backend.forum.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.forum.model.ForumTopicReadState;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ForumTopicReadStateMapper extends BaseMapper<ForumTopicReadState> {

    @Insert("INSERT INTO forum_topic_read_states (topic_id, user_id, last_read_post_number, updated_at) " +
            "VALUES (#{topicId}, #{userId}, #{postNum}, NOW()) " +
            "ON CONFLICT (topic_id, user_id) DO UPDATE SET " +
            "last_read_post_number = GREATEST(forum_topic_read_states.last_read_post_number, EXCLUDED.last_read_post_number), " +
            "updated_at = NOW()")
    int upsert(@Param("topicId") Long topicId, @Param("userId") Long userId, @Param("postNum") int postNum);
}
