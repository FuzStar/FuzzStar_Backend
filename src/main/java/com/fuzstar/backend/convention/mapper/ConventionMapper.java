package com.fuzstar.backend.convention.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.convention.model.Convention;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ConventionMapper extends BaseMapper<Convention> {
}
