package com.fuzstar.backend.recommendation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.recommendation.model.UserInterestSignal;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserInterestSignalMapper extends BaseMapper<UserInterestSignal> {
}
