package com.fuzstar.backend.world.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.world.model.World;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface WorldMapper extends BaseMapper<World> {
}
