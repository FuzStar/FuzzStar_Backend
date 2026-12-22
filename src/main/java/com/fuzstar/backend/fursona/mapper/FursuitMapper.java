package com.fuzstar.backend.fursona.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.fursona.model.Fursuit;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface FursuitMapper extends BaseMapper<Fursuit> {
}
