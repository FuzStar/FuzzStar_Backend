package com.fuzstar.backend.common.outbox;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface DomainEventOutboxMapper extends BaseMapper<DomainEventOutbox> {}
