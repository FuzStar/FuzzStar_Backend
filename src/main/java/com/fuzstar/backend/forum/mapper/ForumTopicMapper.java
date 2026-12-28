package com.fuzstar.backend.forum.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.forum.model.ForumTopic;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ForumTopicMapper extends BaseMapper<ForumTopic> {
}
