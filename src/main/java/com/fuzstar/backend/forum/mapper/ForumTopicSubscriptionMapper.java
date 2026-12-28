package com.fuzstar.backend.forum.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.forum.model.ForumTopicSubscription;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ForumTopicSubscriptionMapper extends BaseMapper<ForumTopicSubscription> {

    @Insert("INSERT INTO forum_topic_subscriptions (topic_id, user_id, level, updated_at) " +
            "VALUES (#{topicId}, #{userId}, #{level}, NOW()) " +
            "ON CONFLICT (topic_id, user_id) DO UPDATE SET level = EXCLUDED.level, updated_at = NOW()")
    int upsert(@Param("topicId") Long topicId, @Param("userId") Long userId, @Param("level") String level);
}
