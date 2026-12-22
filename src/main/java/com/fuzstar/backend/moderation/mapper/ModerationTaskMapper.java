package com.fuzstar.backend.moderation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.moderation.model.ModerationTask;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ModerationTaskMapper extends BaseMapper<ModerationTask> {
}
