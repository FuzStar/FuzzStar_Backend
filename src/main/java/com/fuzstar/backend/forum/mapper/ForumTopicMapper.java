package com.fuzstar.backend.forum.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.forum.model.ForumTopic;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ForumTopicMapper extends BaseMapper<ForumTopic> {

    /**
     * Pessimistic row lock used to serialize floor-number allocation and topic merge operations.
     */
    @Select("SELECT * FROM forum_topics WHERE id = #{id} FOR UPDATE")
    ForumTopic selectByIdForUpdate(@Param("id") Long id);
}
