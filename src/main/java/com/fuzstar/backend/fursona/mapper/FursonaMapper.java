package com.fuzstar.backend.fursona.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.fursona.model.Fursona;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface FursonaMapper extends BaseMapper<Fursona> {
}
