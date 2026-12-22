package com.fuzstar.backend.ops.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fuzstar.backend.ops.model.OpsWebhook;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface OpsWebhookMapper extends BaseMapper<OpsWebhook> {
}
